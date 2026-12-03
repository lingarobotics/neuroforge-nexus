$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$environmentFile = Join-Path $repositoryRoot '.env'
[Environment]::SetEnvironmentVariable('INITIAL_ADMIN_PASSWORD', $null, 'Process')

if (-not (Test-Path $environmentFile)) {
    throw "Copy .env.example to .env and set the required local values before starting the backend."
}

Get-Content $environmentFile | ForEach-Object {
    if ($_ -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') {
        $name = $Matches[1]
        $value = $Matches[2].Trim()
        if ($name -ne 'INITIAL_ADMIN_PASSWORD' -and $value -notmatch '^\s*#') {
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    }
}

$requiredDatabaseSettings = @('POSTGRES_DB', 'POSTGRES_USER', 'POSTGRES_PASSWORD')
$missingDatabaseSettings = @(
    $requiredDatabaseSettings | Where-Object {
        [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_, 'Process'))
    }
)
if ($missingDatabaseSettings.Count -gt 0) {
    throw "Missing required .env setting(s): $($missingDatabaseSettings -join ', '). Secret values were not displayed."
}

# Keep legacy datasource aliases from overriding the shared POSTGRES_* settings.
foreach ($name in @('SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD')) {
    [Environment]::SetEnvironmentVariable($name, $null, 'Process')
}

$backendPortValue = [Environment]::GetEnvironmentVariable('BACKEND_PORT', 'Process')
$backendPort = if ([string]::IsNullOrWhiteSpace($backendPortValue)) { 8081 } else { [int]$backendPortValue }
$existingListener = Get-NetTCPConnection -LocalPort $backendPort -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
if ($existingListener) {
    throw "Port $backendPort is already in use by PID $($existingListener.OwningProcess). Stop the existing backend process before starting a new instance."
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
& (Join-Path $PSScriptRoot 'bootstrap-initial-admin.ps1')
if ($LASTEXITCODE -ne 0) {
    exit $LASTEXITCODE
}
& $maven spring-boot:run
exit $LASTEXITCODE
