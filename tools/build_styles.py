"""Build features from transparent wP.png ... bK.png per theme."""
import sys
from pathlib import Path
import numpy as np
from PIL import Image
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
from vision import ROOT, encode_tiles


def render(folder, symbol, background, size, scale=1):
    tile = Image.new("RGB", (size, size), background)
    if symbol != ".":
        name = ("w" if symbol.isupper() else "b") + symbol.upper()
        side = round(size * scale)
        icon = Image.open(folder / (name + ".png")).convert("RGBA").resize((side, side))
        tile.paste(icon, ((size-side)//2,)*2, icon)
    return tile


if __name__ == "__main__":
    bank = {}
    for folder in Path(sys.argv[1]).iterdir():
        if folder.is_dir():
            tiles = [np.asarray(render(folder, s, bg, 100, scale).resize((40, 40), Image.Resampling.BILINEAR))
                     for scale in (1, .95, .90)
                     for bg in ("#82a364", "#f4e1cd", "#ededed", "#999999", "#484848")
                     for s in ".PNBRQKpnbrqk"]
            bank[folder.name] = encode_tiles(np.stack(tiles)).reshape(-1, 1600)
    np.savez_compressed(ROOT / "models/theme/styles.npz", **bank)
