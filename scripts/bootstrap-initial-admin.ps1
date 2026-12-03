$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$environmentFile = Join-Path $repositoryRoot '.env'
[Environment]::SetEnvironmentVariable('INITIAL_ADMIN_PASSWORD', $null, 'Process')

if (-not (Test-Path $environmentFile)) {
    throw "Copy .env.example to .env and set the required local values before running initial administrator bootstrap."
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

$requiredSettings = @('POSTGRES_DB', 'POSTGRES_USER', 'POSTGRES_PASSWORD', 'KEYCLOAK_ADMIN_CLIENT_SECRET', 'INITIAL_ADMIN_EMAIL')
$missingSettings = @(
    $requiredSettings | Where-Object {
        [string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($_, 'Process'))
    }
)
if ($missingSettings.Count -gt 0) {
    throw "Missing required .env setting(s): $($missingSettings -join ', '). Secret values were not displayed."
}

# Keep legacy datasource aliases from overriding the shared POSTGRES_* settings.
foreach ($name in @('SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME', 'SPRING_DATASOURCE_PASSWORD')) {
    [Environment]::SetEnvironmentVariable($name, $null, 'Process')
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
& $maven spring-boot:run "-Dspring-boot.run.arguments=--spring.main.web-application-type=none --initial.admin.bootstrap-only=true --spring.task.scheduling.enabled=false"
exit $LASTEXITCODE
