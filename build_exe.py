from pathlib import Path

import PyInstaller.__main__


root = Path(__file__).resolve().parent
PyInstaller.__main__.run([
    str(root / "src/app.py"),
    "--name=ChessVision",
    "--onefile",
    "--windowed",
    f"--paths={root / 'src'}",
    f"--add-data={root / 'models/theme'};models/theme",
    f"--add-data={root / 'engines'};engines",
    f"--add-data={root / 'LICENSE'};licenses",
    f"--add-data={root / 'ENGINES.md'};licenses",
])
