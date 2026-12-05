# Bundled chess engines

These are original official binaries, not renamed substitutes. Original copyright and licence notices are retained in each engine directory.

| Engine | Build | Official release / corresponding source |
| --- | --- | --- |
| Stockfish | Stockfish 19, Windows universal | https://github.com/official-stockfish/Stockfish/releases/tag/sf_19 / https://github.com/official-stockfish/Stockfish/archive/refs/tags/sf_19.zip |
| Leela Chess Zero | v0.32.1, Windows CPU DNNL; default 791556.pb.gz network | https://github.com/LeelaChessZero/lc0/releases/tag/v0.32.1 / https://github.com/LeelaChessZero/lc0/archive/refs/tags/v0.32.1.zip |
| Berserk | 14, Windows AVX2 | https://github.com/jhonnold/berserk/releases/tag/14 / https://github.com/jhonnold/berserk/archive/refs/tags/14.zip |
| Ethereal | Official v13.00 asset; executable reports 13.07 (POPCNT) | https://github.com/AndyGrant/Ethereal/releases/tag/v13.00 / https://github.com/AndyGrant/Ethereal/archive/refs/tags/v13.00.zip |

Download the source for the corresponding release above to inspect/rebuild each unmodified GPL engine; consult its build instructions. Stockfish source is also included in its original downloaded directory. Lc0 retains COPYING and bundled DNNL/mimalloc third-party notices. The original default network is retained beside lc0.exe. Do not delete DLLs or network files from that folder.

Ethereal is the legacy free release, not the current paid NNUE product. No paid engine assets are included.

AlphaZero is not bundled: an official local Windows UCI executable and trained model were not found. Leela is a separate engine and is identified as such.

Imported engines are executed locally from their original directories; users must have permission to use and redistribute them. User-specific engine-settings.json files are not part of the release.
