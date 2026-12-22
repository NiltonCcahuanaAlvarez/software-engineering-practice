[CmdletBinding()]
param(
    [ValidateSet('Up', 'Run', 'Test', 'Status', 'Down')]
    [string]$Action = 'Up',
    [string]$MavenRepository
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$dockerCommand = Get-Command docker.exe -ErrorAction SilentlyContinue
$dockerPath = if ($dockerCommand) { $dockerCommand.Source } else { $null }
if (-not $dockerPath) {
    $candidates = @(
        (Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop\resources\bin\docker.exe'),
        (Join-Path $env:ProgramFiles 'Docker\Docker\resources\bin\docker.exe')
    )
    $dockerPath = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
}
if (-not $dockerPath) {
    throw 'No se encontro Docker Desktop. Instalarlo y abrir una nueva terminal.'
}

function Invoke-ProjectDocker {
    param([string[]]$Arguments)
    & $dockerPath --context desktop-linux @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw 'Docker no pudo completar la operacion. Comprueba que Docker Desktop este iniciado en modo Linux containers.'
    }
}

# Cambios de entorno limitados a este proceso; no cambia PATH ni variables del sistema.
$savedEnvironment = @{}
foreach ($name in @('PATH', 'DB_URL', 'DB_USER', 'DB_PASSWORD', 'AIRPORT_CODES',
        'TEST_DATABASE_URL', 'TEST_DATABASE_USER', 'TEST_DATABASE_PASSWORD', 'TEST_REDIS_PORT', 'TEST_BROKER_PORT', 'TEST_BROKER_MANAGEMENT_PORT', 'TEST_BROKER_USER', 'TEST_BROKER_PASSWORD')) {
    $savedEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
Push-Location $projectRoot
try {
    # Tambien permite localizar docker-credential-desktop al descargar imagenes.
    $env:PATH = (Split-Path $dockerPath -Parent) + ';' + $env:PATH
    $engine = Invoke-ProjectDocker -Arguments @('info', '--format', '{{.OSType}}')
    if ($engine.Trim() -ne 'linux') { throw 'Este proyecto requiere Linux containers en Docker Desktop.' }

    if ($Action -eq 'Down') {
        Invoke-ProjectDocker -Arguments @('compose', 'down')
        Write-Host 'Contenedores detenidos. El volumen y sus datos se conservan.'
        return
    }
    if ($Action -eq 'Status') {
        Invoke-ProjectDocker -Arguments @('compose', 'ps')
        return
    }

    Invoke-ProjectDocker -Arguments @('compose', 'config', '--quiet')
    Invoke-ProjectDocker -Arguments @('compose', 'up', '-d', '--wait', '--wait-timeout', '120', 'postgres')
    if ($Action -eq 'Up') {
        Invoke-ProjectDocker -Arguments @('compose', 'ps')
        return
    }

    # Compose interpreta .env. La aplicacion y las pruebas reciben exactamente
    # los mismos valores; no se imprimen las credenciales ni el JSON resuelto.
    $configJson = Invoke-ProjectDocker -Arguments @('compose', 'config', '--format', 'json')
    $database = ($configJson -join "`n" | ConvertFrom-Json).services.postgres
    $port = $database.ports[0].published
    $databaseName = $database.environment.POSTGRES_DB
    $env:DB_URL = 'jdbc:postgresql://127.0.0.1:' + $port + '/' + $databaseName
    $env:DB_USER = $database.environment.POSTGRES_USER
    $env:DB_PASSWORD = $database.environment.POSTGRES_PASSWORD
    if (-not $env:AIRPORT_CODES) { $env:AIRPORT_CODES = 'LIM,CUZ,AQP' }

    $mavenArguments = @('-B')
    if ($MavenRepository) {
        $repositoryPath = if ([IO.Path]::IsPathRooted($MavenRepository)) {
            $MavenRepository
        } else {
            Join-Path $projectRoot $MavenRepository
        }
        $mavenArguments += '-Dmaven.repo.local=' + [IO.Path]::GetFullPath($repositoryPath)
    }
    if ($Action -eq 'Test') {
        Invoke-ProjectDocker -Arguments @('compose', '--profile', 'cache', 'up', '-d', '--wait', '--wait-timeout', '120', 'redis')
        $cacheJson = Invoke-ProjectDocker -Arguments @('compose', '--profile', 'cache', 'config', '--format', 'json')
        $env:TEST_REDIS_PORT = (($cacheJson -join "`n" | ConvertFrom-Json).services.redis.ports[0].published).ToString()
        Invoke-ProjectDocker -Arguments @('compose', '--profile', 'messaging', 'up', '-d', '--wait', '--wait-timeout', '180', 'rabbitmq')
        $brokerJson = Invoke-ProjectDocker -Arguments @('compose', '--profile', 'messaging', 'config', '--format', 'json')
        $brokerConfig = ($brokerJson -join "`n" | ConvertFrom-Json).services.rabbitmq
        $env:TEST_BROKER_PORT = ($brokerConfig.ports | Where-Object { $_.target -eq 5672 }).published.ToString()
        $env:TEST_BROKER_MANAGEMENT_PORT = ($brokerConfig.ports | Where-Object { $_.target -eq 15672 }).published.ToString()
        $env:TEST_BROKER_USER = $brokerConfig.environment.RABBITMQ_DEFAULT_USER
        $env:TEST_BROKER_PASSWORD = $brokerConfig.environment.RABBITMQ_DEFAULT_PASS
        $env:TEST_DATABASE_URL = $env:DB_URL
        $env:TEST_DATABASE_USER = $env:DB_USER
        $env:TEST_DATABASE_PASSWORD = $env:DB_PASSWORD
        $mavenArguments += @('-Pintegration', 'verify')
    } else {
        # Perfil local: Swagger/OpenAPI sin token y escucha sólo en 127.0.0.1. Las reservas siguen exigiendo JWT.
        $mavenArguments += @('spring-boot:run', '-Dspring-boot.run.profiles=local')
    }
    & (Join-Path $projectRoot 'mvnw.cmd') @mavenArguments
    if ($LASTEXITCODE -ne 0) { throw 'Maven termino con errores; revisar la salida anterior.' }
} finally {
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
    Pop-Location
}
