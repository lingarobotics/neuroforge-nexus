$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$environmentFile = Join-Path $repositoryRoot '.env'

if (-not (Test-Path $environmentFile)) {
    throw "Copy .env.example to .env and set the required local values before starting the backend."
}

Get-Content $environmentFile | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
        $name = $Matches[1]
        $value = $Matches[2].Trim()
        if ($value -notmatch '^\s*#') {
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    }
}

$maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
if (-not $maven) {
    $mavenRoot = Join-Path $env:USERPROFILE '.maven'
    if (Test-Path $mavenRoot) {
        $maven = Get-ChildItem $mavenRoot -Filter mvn.cmd -File -Recurse |
            Sort-Object FullName -Descending |
            Select-Object -First 1 -ExpandProperty FullName
    }
}
if (-not $maven) {
    throw 'Maven was not found. Install Maven 3.9.15 or add mvn.cmd to PATH.'
}

Set-Location (Join-Path $repositoryRoot 'backend')
& $maven spring-boot:run
exit $LASTEXITCODE
