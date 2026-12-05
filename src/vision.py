"""Screen board detection and calibrated piece recognition."""
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
import json
import sys

import chess
from PIL import Image, ImageChops, ImageStat

ROOT = Path(sys._MEIPASS) if getattr(sys, "frozen", False) else Path(__file__).resolve().parents[1]
SYMBOLS = {"pawn": "p", "knight": "n", "bishop": "b", "rook": "r", "queen": "q", "king": "k"}


def pixel_data(image):
    return image.get_flattened_data() if hasattr(image, "get_flattened_data") else image.getdata()


def feature(tile):
    """Ignore colored board/highlight pixels, retaining neutral piece ink."""
    tile = tile.convert("RGB").resize((40, 40), Image.Resampling.BILINEAR)
    background = tile.getpixel((2, 20))
    values = []
    for index, (r, g, b) in enumerate(pixel_data(tile)):
        x, y = index % 40, index // 40
        coordinate = (x < 7 and y < 15) or (x > 29 and y > 29)
        border = x < 2 or x > 37 or y < 2 or y > 37
        if coordinate or border or max(r, g, b) - min(r, g, b) > 18 or max(
                abs(channel-bg) for channel, bg in zip((r, g, b), background)) < 10:
            values.append(0)
        else:
            # Shape + color: dark outlines remain visible, white fills are brighter.
            values.append(95 if (r + g + b) / 3 < 155 else 240)
    out = Image.new("L", (40, 40))
    out.putdata(values)
    return out


def theme_feature(tile):
    tile = tile.convert("RGB").resize((40, 40), Image.Resampling.BILINEAR)
    # Sample the margins, away from the piece and coordinate labels.
    samples = [tile.getpixel((x, y)) for x in (2, 3, 36, 37) for y in range(14, 27)]
    background = tuple(sorted(pixel[i] for pixel in samples)[len(samples)//2] for i in range(3))
    data = []
    for index, pixel in enumerate(pixel_data(tile)):
        x, y = index % 40, index // 40
        delta = max(abs(a-b) for a,b in zip(pixel, background))
        if min(x, y, 39-x, 39-y) < 2 or (x < 7 and y < 15) or (x > 29 and y > 29) or delta < 20:
            data.append((0, 0, 0))
        else:
            data.append(tuple(80 + channel * 175 // 255 for channel in pixel))
    out = Image.new("RGB", (40, 40))
    out.putdata(data)
    return out


def board_tiles(image):
    for row in range(8):
        for col in range(8):
            yield row, col, image.crop((round(col*image.width/8), round(row*image.height/8),
                                        round((col+1)*image.width/8), round((row+1)*image.height/8)))


def calibrate():
    source = ROOT / "data/processed/starting-position"
    if not source.exists():
        raise FileNotFoundError("The supplied starting-position crops are missing.")
    destination = ROOT / "models/theme"
    destination.mkdir(parents=True, exist_ok=True)
    templates = []
    for path in sorted((source / "squares").glob("*/*.png")):
        label = path.parent.name
        name = f"{label}_{path.stem}.png"
        feature(Image.open(path)).save(destination / name)
        templates.append({"file": name, "label": label})
    board = Image.open(source / "board.png").convert("RGB")
    size = board.width // 8
    colors = []
    for col in (0, 1):
        square = board.crop((col * size, 2 * size, (col + 1) * size, 3 * size))
        colors.append(list(Counter(pixel_data(square)).most_common(1)[0][0]))
    metadata = {"type": "same-theme nearest-template classifier", "neural_training": False,
                "source": "human-labeled starting-position screenshot", "templates": templates, "board_colors": colors}
    (destination / "theme.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    return metadata


@dataclass
class Recognition:
    board: chess.Board
    confidence: float
    worst_error: float
    uncertain: list
    tiles: dict


class BoardReader:
    def __init__(self):
        path = ROOT / "models/theme/theme.json"
        if not path.exists():
            calibrate()
        self.metadata = json.loads(path.read_text(encoding="utf-8"))
        self.colors = self.metadata["board_colors"]
        self.templates = [(entry["label"], Image.open(path.parent / entry["file"]).copy()) for entry in self.metadata["templates"]]
        self.encode = feature

    @classmethod
    def from_reference(cls, image, orientation, position):
        if not position.is_valid():
            raise ValueError("The reference position is invalid.")
        reader = cls.__new__(cls)
        reader.encode = theme_feature
        reader.templates = []
        for row, col, tile in board_tiles(image):
            square = chess.square(col, 7-row) if orientation == "white" else chess.square(7-col, row)
            piece = position.piece_at(square)
            label = ("white_" if piece.color else "black_") + chess.piece_name(piece.piece_type) if piece else "empty"
            reader.templates.append((label, reader.encode(tile)))
        if len({label for label, _ in reader.templates}) != 13:
            raise ValueError("Use a reference showing all six piece types for both colors and an empty square.")
        if reader.read(image, orientation).uncertain:
            raise ValueError("Some reference pieces look identical. Select the 64 squares closely and use a clear reference board.")
        return reader

    def read(self, image, orientation="white"):
        image = image.convert("RGB")
        board = chess.Board(None)
        errors, uncertain, tiles = [], [], {}
        for row in range(8):
            for col in range(8):
                tile = image.crop((round(col*image.width/8), round(row*image.height/8), round((col+1)*image.width/8), round((row+1)*image.height/8)))
                encoded = self.encode(tile)
                by_class = {}
                for label, template in self.templates:
                    channels = ImageStat.Stat(ImageChops.difference(encoded, template)).mean
                    error = sum(channels) / (255 * len(channels))
                    by_class[label] = min(error, by_class.get(label, 1))
                ranked = sorted(by_class.items(), key=lambda item: item[1])
                label, error = ranked[0]
                file = col if orientation == "white" else 7-col
                rank = 7-row if orientation == "white" else row
                square = chess.square(file, rank)
                if label != "empty":
                    color, kind = label.split("_")
                    symbol = SYMBOLS[kind]
                    board.set_piece_at(square, chess.Piece.from_symbol(symbol.upper() if color == "white" else symbol))
                if error > 0.13 or ranked[1][1] - error < 0.007:
                    uncertain.append(chess.square_name(square))
                errors.append(error)
                tiles[square] = tile
        return Recognition(board, 1-sum(errors)/64, max(errors), uncertain, tiles)

    def detect(self, source):
        """Find eight alternating background runs in both axes, then check corners."""
        factor = min(1.0, 1280/source.width)
        image = source.convert("RGB").resize((round(source.width*factor), round(source.height*factor)), Image.Resampling.NEAREST)
        pixels = image.load()

        def similar(a, b):
            return max(abs(a[i]-b[i]) for i in range(3)) <= 10

        def runs(values):
            output = []
            start, old = 0, values[0]
            for i, value in enumerate(values[1:], 1):
                if value != old:
                    output.append((start, i, old))
                    start, old = i, value
            output.append((start, len(values), old))
            return output

        def sequences(line):
            # Browser scaling/antialiasing creates narrow non-background seams.
            line = [run for run in line if run[1]-run[0] > 3]
            for start in range(len(line)-7):
                group = line[start:start+8]
                widths = [b-a for a, b, _ in group]
                unit = sum(widths)/8
                if unit < 20 or max(abs(w-unit) for w in widths) > max(2, unit*.07):
                    continue
                colors = (group[0][2], group[1][2])
                if similar(*colors) or any(not similar(run[2], colors[i%2]) for i, run in enumerate(group)):
                    continue
                yield group[0][0], group[-1][1], colors

        seen = set()
        for y in range(0, image.height, 5):
            for left, right, colors in sequences(runs([pixels[x, y] for x in range(image.width)])):
                key = (left, right)
                if key in seen:
                    continue
                seen.add(key)
                side = right-left
                # A last-move highlight or rank label can interrupt a whole
                # file. Look for the vertical grid across the board.
                for offset in (file + margin for margin in (.94, .07, .87) for file in range(8)):
                    x = min(image.width-1, round(left + side/8*offset))
                    for top, bottom, _ in sequences(runs([pixels[x, yy] for yy in range(image.height)])):
                        if abs(bottom-top-side) > 4 or not top <= y < bottom:
                            continue
                        hits = [0, 0]
                        for row in range(8):
                            for col in range(8):
                                px = min(image.width-1, round(left+(col+.92)*side/8))
                                py = min(image.height-1, round(top+(row+.06)*(bottom-top)/8))
                                for parity in (0, 1):
                                    hits[parity] += similar(pixels[px, py], colors[(row+col+parity)%2])
                        if max(hits) >= 46:
                            return tuple(round(v/factor) for v in (left, top, right, bottom))
        raise ValueError("Board not found. Click Select area and drag around the 64 squares.")
