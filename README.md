# Chess Vision v6

Download **ChessVision.exe** from the v6 GitHub release and run it on Windows x64. The executable includes the runtime, piece templates and four engines. See [QUICKSTART.md](QUICKSTART.md) for board selection and theme setup. For this standalone release, launch the EXE directly.

Automatic recognition checks the original style and twelve additional piece sets. Choose Stockfish for quick analysis or Team to compare replies from the bundled engines. Use the board only for practice and permitted analysis.

## Build from this snapshot

Use Windows x64 and Python 3.11.9. Obtain the official engine builds listed in [ENGINES.md](ENGINES.md). Extract each into its own subdirectory under `engines`, keeping its original resources, notices and DLLs. Leela uses the 791556.pb.gz network.

```powershell
py -3.11 -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-build.txt
.\.venv\Scripts\python.exe build_exe.py
```

The build produces `dist/ChessVision.exe`. Run it with `--self-test` to test the bundled engines. The report is written to `self-test.json` beside the executable.

Application by dARKsHADOW. See [LICENSE](LICENSE) for the application license and [ENGINES.md](ENGINES.md) for engine credits and corresponding source. The release uses [python-chess 1.11.2](https://pypi.org/project/chess/1.11.2/#files) and [Pillow 13.0.0](https://pypi.org/project/pillow/13.0.0/#files).

