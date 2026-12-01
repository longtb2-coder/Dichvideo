$ErrorActionPreference = 'Stop'
$desktop = Split-Path -Parent $PSScriptRoot
$python = if ($env:DICHVIDEO_PYTHON) { $env:DICHVIDEO_PYTHON } else { 'python' }
& $python -m PyInstaller --noconfirm --clean --onefile --name dichvideo-translate-worker --specpath $PSScriptRoot --distpath (Join-Path $desktop 'worker-dist') --workpath (Join-Path $desktop 'worker-build') (Join-Path $PSScriptRoot 'translate_worker.py')
