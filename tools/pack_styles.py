"""Convert the Windows feature bank into two bit planes per Android template."""
from pathlib import Path
import numpy as np
import struct
from PIL import Image

root = Path(__file__).resolve().parents[1]
assets = root / 'app/src/main/assets'
bank = np.load(root.parent / 'chess-vision/models/theme/styles.npz')
symbols = '.PNBRQKpnbrqk'
original = []
for file in sorted((assets/'theme').glob('*.png')):
    side, kind, *_ = file.stem.split('_') + ['']
    piece = '.' if side == 'empty' else 'pnbrqk'['pawn knight bishop rook queen king'.split().index(kind)]
    original.append((piece.upper() if side == 'white' else piece, np.array(Image.open(file).convert('L')).ravel()))
groups = [original] + [[(symbols[i%13], row) for i,row in enumerate(bank[name])] for name in sorted(bank.files)]
with (assets/'styles.bin').open('wb') as f:
    f.write(struct.pack('>H', len(groups)))
    for group in groups:
        seen = set()
        rows = []
        for symbol, row in group:
            packed = np.packbits(np.concatenate((row>0,row>150))).tobytes()
            assert len(packed)==400
            if (symbol,packed) not in seen:
                rows.append(symbol.encode()+packed)
                seen.add((symbol,packed))
        f.write(struct.pack('>H', len(rows)))
        f.writelines(rows)
