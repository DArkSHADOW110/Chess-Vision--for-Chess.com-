"""Screen board detection and calibrated piece recognition."""
from collections import Counter
from dataclasses import dataclass
from pathlib import Path
import json
import sys

import chess
from PIL import Image
import cv2
import numpy as np

ROOT = Path(sys._MEIPASS) if getattr(sys, "frozen", False) else Path(__file__).resolve().parents[1]
SYMBOLS = {"pawn": "p", "knight": "n", "bishop": "b", "rook": "r", "queen": "q", "king": "k"}


def pixel_data(image):
    return image.get_flattened_data() if hasattr(image, "get_flattened_data") else image.getdata()


def encode_tiles(rgb, custom=False):
    """Extract all silhouettes at once, excluding corner labels and borders."""
    data = rgb.astype(np.int16)
    margins = data[:, 14:27, [2, 3, 36, 37], :]
    background = np.median(margins, axis=(1, 2)).astype(np.int16)
    distance = np.abs(data - background[:, None, None, :]).max(axis=3)
    keep = distance >= (20 if custom else 10)
    keep[:, :2] = keep[:, 38:] = False
    keep[:, :, :2] = keep[:, :, 38:] = False
    keep[:, :15, :7] = keep[:, 29:, 29:] = False
    if custom:
        return np.where(keep[..., None], 80 + data.astype(np.int32)*175//255, 0).astype(np.uint8)
    keep &= np.ptp(data, axis=3) <= 18
    return np.where(keep, np.where(data.sum(axis=3) < 465, 95, 240), 0).astype(np.uint8)


def feature(tile):
    resized = tile.convert("RGB").resize((40, 40), Image.Resampling.BILINEAR)
    return Image.fromarray(encode_tiles(np.asarray(resized)[None])[0])


def theme_feature(tile):
    resized = tile.convert("RGB").resize((40, 40), Image.Resampling.BILINEAR)
    return Image.fromarray(encode_tiles(np.asarray(resized)[None], custom=True)[0])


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
        self.prepare_templates()
        bank = path.parent / "styles.npz"
        if bank.exists():
            with np.load(bank, allow_pickle=False) as styles:
                self.styles = {name: styles[name] for name in styles.files}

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
        reader.prepare_templates()
        if reader.read(image, orientation).uncertain:
            raise ValueError("Some reference pieces look identical. Select the 64 squares closely and use a clear reference board.")
        return reader

    def prepare_templates(self):
        self.styles = {}
        self.last_pixels = None
        self.last_match = None
        self.symbols = []
        for label, _ in self.templates:
            if label == "empty":
                self.symbols.append(".")
            else:
                color, kind = label.split("_")
                symbol = SYMBOLS[kind]
                self.symbols.append(symbol.upper() if color == "white" else symbol)
        self.matrix = np.stack([np.asarray(t).ravel() for _, t in self.templates])
        self.symbols = np.array(self.symbols)
        self.classes = np.array(list(".PNBRQKpnbrqk"))

    def classify(self, image):
        reduced = np.asarray(image.resize((320, 320), Image.Resampling.BILINEAR))
        if self.last_pixels is not None and np.array_equal(reduced, self.last_pixels):
            return self.last_match
        tiles = reduced.reshape(8, 40, 8, 40, 3).transpose(0, 2, 1, 3, 4).reshape(64, 40, 40, 3)
        samples = encode_tiles(tiles, self.encode is theme_feature).reshape(64, -1)
        distances, indices = cv2.batchDistance(samples, self.matrix, cv2.CV_32S,
                                               normType=cv2.NORM_L1, K=len(self.matrix))
        scores = np.full((64, 13), np.inf)
        for column, symbol in enumerate(self.classes):
            hits = self.symbols[indices] == symbol
            scores[:, column] = np.where(hits, distances, 2**30).min(axis=1)
        best = scores.min(axis=1).sum()
        # Choose one consistent piece family for all 64 squares.
        selected = None
        # Every built-in set has a zero-valued empty template.
        occupied = np.flatnonzero(samples.any(axis=1))
        active = samples[occupied]
        for matrix in self.styles.values():
            if not len(active):
                break
            costs, _ = cv2.batchDistance(active, matrix, cv2.CV_32S,
                                         normType=cv2.NORM_L1, K=1)
            total = costs[:, 0].sum()
            if total < best:
                best, selected = total, matrix
        if selected is not None:
            costs, order = cv2.batchDistance(samples, selected, cv2.CV_32S,
                                             normType=cv2.NORM_L1, K=len(selected))
            scores.fill(np.inf)
            np.minimum.at(scores, (np.arange(64)[:, None], order % 13), costs)
        scores /= 255 * samples.shape[1]
        ranked = np.argsort(scores, axis=1)
        errors = np.take_along_axis(scores, ranked[:, :2], axis=1)
        symbols = self.classes[ranked[:, 0]]
        uncertain = (errors[:, 0] > .13) | (errors[:, 1]-errors[:, 0] < .007)
        self.last_match = symbols, errors[:, 0], uncertain
        self.last_pixels = reduced
        return self.last_match

    def read(self, image, orientation="white"):
        if image.mode != "RGB":
            image = image.convert("RGB")
        symbols, errors, ambiguous = self.classify(image)
        board = chess.Board(None)
        uncertain, tiles = [], {}
        for row, col, tile in board_tiles(image):
            index = row*8 + col
            square = chess.square(col, 7-row) if orientation == "white" else chess.square(7-col, row)
            if symbols[index] != ".":
                board.set_piece_at(square, chess.Piece.from_symbol(str(symbols[index])))
            if ambiguous[index]:
                uncertain.append(chess.square_name(square))
            tiles[square] = tile
        return Recognition(board, 1-float(errors.mean()), float(errors.max()), uncertain, tiles)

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
                            return refine_box(source, tuple(round(v/factor) for v in (left, top, right, bottom)))
        box = grid_box(image)
        if box:
            return refine_box(source, tuple(round(v/factor) for v in box))
        raise ValueError("Board not found. Click Select area and drag around the 64 squares.")


def grid_box(image):
    """Find regularly spaced edges even when resampling breaks flat color runs."""
    rgb = np.asarray(image, dtype=np.int16)

    def axes(data):
        delta = np.abs(np.diff(data, axis=1)).max(axis=2)
        edges = (delta > 9).astype(np.uint8)
        lines = cv2.erode(edges, np.ones((6, 1), np.uint8)).sum(axis=0).astype(float)
        peaks = np.argsort(lines)[::-1][:90]
        peaks = peaks[lines[peaks] >= 35]
        if len(peaks) < 6:
            return []
        peaks.sort()
        # Fit the first and seventh interior line, scoring all seven.
        a, b = np.triu_indices(len(peaks), 1)
        unit = (peaks[b]-peaks[a])/6
        starts = peaks[a]+1-unit
        valid = (unit >= 11) & (starts >= -2) & (starts+8*unit <= data.shape[1]+2)
        starts, unit = starts[valid], unit[valid]
        points = np.rint(starts[:, None]+unit[:, None]*np.arange(1,8)).astype(int)-1
        strengths = np.maximum.reduce([lines[points+d] for d in (-1,0,1)])
        score = np.minimum(strengths, unit[:, None]*8).sum(axis=1)
        return [(starts[i], unit[i]) for i in np.argsort(-score)[:50]
                if (strengths[i] > unit[i]*1.4).sum() >= 6]

    xs, ys = axes(rgb), axes(rgb.transpose(1,0,2))
    parity = np.indices((8,8)).sum(axis=0)%2
    for left, dx in xs:
        for top, dy in ys:
            if abs(dx-dy) > .65:
                continue
            unit = (dx+dy)/2
            x, y = left+4*(dx-unit), top+4*(dy-unit)
            cols = np.clip((x+(np.arange(8)+.91)*unit).astype(int),0,image.width-1)
            rows = np.clip((y+(np.arange(8)+.10)*unit).astype(int),0,image.height-1)
            samples = rgb[rows[:,None], cols]
            colors = np.array([np.median(samples[parity==i], axis=0) for i in (0,1)])
            if np.max(abs(colors[0]-colors[1])) < 18:
                continue
            hits = np.max(abs(samples-colors[parity]),axis=2) < 17
            if hits.sum() >= 46 and min(hits.sum(axis=0).min(), hits.sum(axis=1).min()) >= 3:
                return max(0,x), max(0,y), min(image.width,x+8*unit), min(image.height,y+8*unit)
    return None





def refine_box(source, box):
    """Fit internal seams at native resolution to remove browser scaling offsets."""
    left, top, right, bottom = box
    data = np.asarray(source.crop(box).convert("RGB"), dtype=np.int16)

    def fit(rgb, offset, limit):
        step = rgb.shape[1]/8
        radius = max(3, round(step*.07))
        edges = []
        for i in range(1, 8):
            start = round(i*step)-radius
            band = rgb[:, start:start+2*radius+1]
            strength = np.abs(np.diff(band, axis=1)).max(axis=2).clip(0, 90).sum(axis=0)
            edges.append(start+1+strength.argmax())
        pitch, origin = np.polyfit(np.arange(1,8), edges, 1)
        return max(0, offset+round(origin)), min(limit, offset+round(origin+pitch*8))

    x1, x2 = fit(data, left, source.width)
    y1, y2 = fit(data.transpose(1,0,2), top, source.height)
    return x1, y1, x2, y2
