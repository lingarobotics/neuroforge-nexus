$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
Set-Location (Join-Path $repositoryRoot 'frontend')

if (-not (Test-Path 'node_modules')) {
    throw 'Frontend dependencies are missing. Run npm ci from the frontend directory first.'
}

npm start -- --host 0.0.0.0 --port 4200
exit $LASTEXITCODE
