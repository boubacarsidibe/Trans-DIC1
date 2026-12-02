<#
.SYNOPSIS
    Prometheus et Grafana en natif sur un poste Windows, sans Docker.

.DESCRIPTION
    Équivalent natif du profil Compose « observability » (docs/devops/observability.md), pour un poste qui ne peut
    pas faire tourner Docker. Le script :
      1. vérifie que Prometheus et Grafana sont présents dans .tools/observability (ignoré par Git) ; avec -Download,
         il télécharge les archives officielles Windows et vérifie leur empreinte SHA-256 ;
      2. lit METRICS_SCRAPE_TOKEN et GRAFANA_ADMIN_PASSWORD dans .env et les génère s'ils manquent (le backend doit
         alors être redémarré avec .env chargé pour connaître le jeton) ;
      3. génère une configuration native : adresses localhost à la place des noms de conteneurs ; règles d'alerte
         (observability/prometheus/alerts.yml) et tableau Grafana (observability/grafana/dashboards) lus en place ;
      4. démarre Prometheus puis Grafana, vérifie la collecte du backend et reste au premier plan : Ctrl+C arrête tout.

    Sans Alertmanager ni Jaeger : les alertes se lisent dans Prometheus (menu Alerts), sans envoi d'e-mail.

.PARAMETER Download
    Autorise le téléchargement des outils absents (environ 125 Mo pour Prometheus et 280 Mo pour Grafana).
.PARAMETER ApiPort
    Port du backend à collecter. Par défaut : 8080, ou 8090 (scripts/run-backend-parallel.ps1) si seul celui-ci répond.
.PARAMETER PrometheusPort
    Port de l'interface Prometheus (127.0.0.1 uniquement).
.PARAMETER GrafanaPort
    Port de l'interface Grafana (127.0.0.1 uniquement).
#>
[CmdletBinding()]
param(
    [switch]$Download,
    [int]$ApiPort = 8080,
    [int]$PrometheusPort = 9090,
    [int]$GrafanaPort = 3000
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$scriptDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
$repositoryRoot = Split-Path -Parent $scriptDirectory
. (Join-Path $scriptDirectory 'lib\dev-tools.ps1')

# Mêmes versions que docker-compose.yml.
$prometheusVersion = '3.5.0'
$grafanaVersion = '12.1.1'

$envFile = Join-Path $repositoryRoot '.env'
$toolsDirectory = Join-Path $repositoryRoot '.tools\observability'
$runDirectory = Join-Path $toolsDirectory 'run'
$alertRules = Join-Path $repositoryRoot 'observability\prometheus\alerts.yml'
$dashboardsDirectory = Join-Path $repositoryRoot 'observability\grafana\dashboards'

$tools = @(
    [pscustomobject]@{
        Name        = 'Prometheus'
        Folder      = "prometheus-$prometheusVersion.windows-amd64"
        Executable  = 'prometheus.exe'
        Archive     = "prometheus-$prometheusVersion.windows-amd64.zip"
        Url         = "https://github.com/prometheus/prometheus/releases/download/v$prometheusVersion/prometheus-$prometheusVersion.windows-amd64.zip"
        ChecksumUrl = "https://github.com/prometheus/prometheus/releases/download/v$prometheusVersion/sha256sums.txt"
    },
    [pscustomobject]@{
        Name        = 'Grafana'
        Folder      = "grafana-$grafanaVersion"
        Executable  = 'bin\grafana.exe'
        Archive     = "grafana-$grafanaVersion.windows-amd64.zip"
        Url         = "https://dl.grafana.com/oss/release/grafana-$grafanaVersion.windows-amd64.zip"
        ChecksumUrl = "https://dl.grafana.com/oss/release/grafana-$grafanaVersion.windows-amd64.zip.sha256"
    }
)

function New-RandomHex([int]$Bytes) {
    $buffer = New-Object byte[] $Bytes
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($buffer) } finally { $generator.Dispose() }
    return ([System.BitConverter]::ToString($buffer) -replace '-', '').ToLowerInvariant()
}

function Read-EnvFile([string]$Path) {
    $values = @{}
    if (Test-Path -LiteralPath $Path -PathType Leaf) {
        foreach ($line in Get-Content -LiteralPath $Path -Encoding UTF8) {
            if ($line -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { $values[$Matches[1]] = $Matches[2].Trim() }
        }
    }
    return $values
}

# Renvoie la valeur de .env ; si elle est absente ou vide, la génère et l'écrit (sans toucher aux autres lignes).
function Get-OrCreateEnvValue([string]$Name, [scriptblock]$Generator) {
    $values = Read-EnvFile $envFile
    if ($values.ContainsKey($Name) -and -not [string]::IsNullOrWhiteSpace($values[$Name])) { return $values[$Name] }
    $value = & $Generator
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    if ($values.ContainsKey($Name)) {
        $lines = Get-Content -LiteralPath $envFile -Encoding UTF8
        $updated = foreach ($line in $lines) {
            if ($line -match "^\s*$Name\s*=\s*$") { "$Name=$value" } else { $line }
        }
        Set-Content -LiteralPath $envFile -Value $updated -Encoding UTF8
    }
    else {
        $prefix = ''
        if (Test-Path -LiteralPath $envFile -PathType Leaf) {
            $text = [System.IO.File]::ReadAllText($envFile)
            if ($text.Length -gt 0 -and -not $text.EndsWith("`n")) { $prefix = "`r`n" }
        }
        [System.IO.File]::AppendAllText($envFile, "$prefix$Name=$value`r`n", $utf8)
    }
    $script:generatedSecrets.Add($Name)
    return $value
}

function Get-ToolExecutable($Tool) {
    return (Join-Path (Join-Path $toolsDirectory $Tool.Folder) $Tool.Executable)
}

function Get-ExpectedSha256($Tool, [string]$ChecksumFile) {
    foreach ($line in Get-Content -LiteralPath $ChecksumFile) {
        $parts = @($line.Trim() -split '\s+')
        if ($parts.Count -ge 2 -and $parts[1].TrimStart('*') -eq $Tool.Archive) { return $parts[0].ToLowerInvariant() }
        if ($parts.Count -eq 1 -and $parts[0] -match '^[0-9a-fA-F]{64}$') { return $parts[0].ToLowerInvariant() }
    }
    throw "Empreinte SHA-256 de $($Tool.Archive) introuvable dans $($Tool.ChecksumUrl)"
}

function Install-Tool($Tool) {
    $downloads = Join-Path $toolsDirectory 'downloads'
    New-Item -ItemType Directory -Force -Path $downloads | Out-Null
    $archive = Join-Path $downloads $Tool.Archive
    $checksum = Join-Path $downloads ($Tool.Archive + '.sha256')
    Write-Host "  téléchargement de $($Tool.Name) : $($Tool.Url)"
    Invoke-WebRequest -UseBasicParsing -Uri $Tool.ChecksumUrl -OutFile $checksum
    Invoke-WebRequest -UseBasicParsing -Uri $Tool.Url -OutFile $archive
    $expected = Get-ExpectedSha256 $Tool $checksum
    $actual = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($actual -ne $expected) {
        Remove-Item -LiteralPath $archive -Force
        throw "Empreinte SHA-256 incorrecte pour $($Tool.Archive) : archive supprimée, rien n'est installé."
    }
    Write-Host "  empreinte SHA-256 vérifiée, extraction"
    $tar = Join-Path $env:SystemRoot 'System32\tar.exe'
    if (Test-Path -LiteralPath $tar -PathType Leaf) {
        & $tar -xf $archive -C $toolsDirectory
        if ($LASTEXITCODE -ne 0) { throw "Extraction de $($Tool.Archive) impossible (tar, code $LASTEXITCODE)" }
    }
    else {
        Expand-Archive -LiteralPath $archive -DestinationPath $toolsDirectory -Force
    }
    if (-not (Test-Path -LiteralPath (Get-ToolExecutable $Tool) -PathType Leaf)) {
        throw "$($Tool.Executable) introuvable après extraction dans $toolsDirectory\$($Tool.Folder)"
    }
    Remove-Item -LiteralPath $archive, $checksum -Force
}

# Code HTTP de la réponse, 0 si le serveur ne répond pas.
function Get-HttpStatus([string]$Url, [string]$BearerToken) {
    try {
        $request = [System.Net.HttpWebRequest]::Create($Url)
        $request.Proxy = $null
        $request.Timeout = 5000
        if ($BearerToken) { $request.Headers['Authorization'] = "Bearer $BearerToken" }
        $response = $request.GetResponse()
        $status = [int]$response.StatusCode
        $response.Close()
        return $status
    }
    catch [System.Net.WebException] {
        if ($null -ne $_.Exception.Response) { return [int]$_.Exception.Response.StatusCode }
        return 0
    }
}

function Wait-Ready([string]$Name, [string]$Url, $Process, [string[]]$Logs, [int]$TimeoutSeconds = 120) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if ($Process.HasExited) {
            Write-LogTail $Logs 30
            throw "$Name s'est arrêté au démarrage (code $($Process.ExitCode)). Journaux : $($Logs -join ', ')"
        }
        if (Test-HttpOk $Url) { return }
        Start-Sleep -Seconds 1
    }
    Write-LogTail $Logs 30
    throw "$Name ne répond pas sur $Url après $TimeoutSeconds s"
}

function ConvertTo-ForwardSlash([string]$Path) { return ($Path -replace '\\', '/') }

$script:generatedSecrets = New-Object System.Collections.Generic.List[string]
$started = New-Object System.Collections.Generic.List[object]

try {
    if (-not (Test-WindowsHost)) { throw 'Script prévu pour Windows : ailleurs, utiliser docker compose --profile observability.' }

    # --- 1. Outils -----------------------------------------------------------------------------------
    Write-Host '1/4 Outils'
    New-Item -ItemType Directory -Force -Path $toolsDirectory | Out-Null
    $missing = @($tools | Where-Object { -not (Test-Path -LiteralPath (Get-ToolExecutable $_) -PathType Leaf) })
    if ($missing.Count -gt 0 -and -not $Download) {
        Write-Host ("  absents : " + (($missing | ForEach-Object { "$($_.Name) ($($_.Url))" }) -join ', ')) -ForegroundColor Yellow
        Write-Host '  Relancer avec -Download pour les télécharger depuis les sites officiels (empreinte SHA-256 vérifiée).'
        exit 3
    }
    if ($missing.Count -gt 0) {
        [System.Net.ServicePointManager]::SecurityProtocol = [System.Net.ServicePointManager]::SecurityProtocol -bor [System.Net.SecurityProtocolType]::Tls12
        $ProgressPreference = 'SilentlyContinue'
        foreach ($tool in $missing) { Install-Tool $tool }
    }
    foreach ($tool in $tools) { Write-Host "  $($tool.Name) : $(Get-ToolExecutable $tool)" }

    foreach ($port in @($PrometheusPort, $GrafanaPort)) {
        if (-not (Test-TcpPortFree $port)) { throw "Le port $port est déjà utilisé (une instance précédente tourne encore ?)." }
    }

    # --- 2. Secrets et backend ------------------------------------------------------------------------
    Write-Host '2/4 Secrets et backend'
    $scrapeToken = Get-OrCreateEnvValue 'METRICS_SCRAPE_TOKEN' { New-RandomHex 32 }
    $grafanaPassword = Get-OrCreateEnvValue 'GRAFANA_ADMIN_PASSWORD' { 'Dev-' + (New-RandomHex 8) }
    if ($script:generatedSecrets.Count -gt 0) {
        Write-Host ("  ajouté à .env : " + ($script:generatedSecrets -join ', ') + " (valeurs non affichées)") -ForegroundColor Green
    }
    if ($scrapeToken.Length -lt 32) { throw 'METRICS_SCRAPE_TOKEN fait moins de 32 caractères dans .env : le backend l''ignorerait.' }

    if (-not $PSBoundParameters.ContainsKey('ApiPort')) {
        foreach ($candidate in @(8080, 8090)) {
            if (Test-HttpOk "http://127.0.0.1:$candidate/actuator/health") { $ApiPort = $candidate; break }
        }
    }
    $metricsUrl = "http://127.0.0.1:$ApiPort/actuator/prometheus"
    $metricsStatus = Get-HttpStatus $metricsUrl $scrapeToken
    switch ($metricsStatus) {
        200 { Write-Host "  backend sur le port $ApiPort : métriques accessibles avec le jeton" -ForegroundColor Green }
        0 { Write-Host "  aucun backend sur le port $ApiPort : les courbes resteront vides jusqu'à son démarrage (avec .env chargé)." -ForegroundColor Yellow }
        default {
            Write-Host "  le backend du port $ApiPort refuse le jeton (HTTP $metricsStatus) : il a démarré sans METRICS_SCRAPE_TOKEN." -ForegroundColor Yellow
            Write-Host '  Le redémarrer avec .env chargé, par exemple : scripts/run-backend-parallel.ps1 (port 8090, mesures simulées).' -ForegroundColor Yellow
        }
    }

    # --- 3. Configuration native ----------------------------------------------------------------------
    Write-Host '3/4 Configuration'
    $provisioning = Join-Path $runDirectory 'grafana-provisioning'
    foreach ($directory in @($runDirectory, (Join-Path $provisioning 'datasources'), (Join-Path $provisioning 'dashboards'))) {
        New-Item -ItemType Directory -Force -Path $directory | Out-Null
    }
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    $tokenFile = Join-Path $runDirectory 'scrape-token'
    [System.IO.File]::WriteAllText($tokenFile, $scrapeToken, $utf8)

    $prometheusConfig = Join-Path $runDirectory 'prometheus.yml'
    [System.IO.File]::WriteAllText($prometheusConfig, @"
# Généré par scripts/run-observability-native.ps1 à chaque démarrage : modifier observability/prometheus/prometheus.yml.
global:
  scrape_interval: 15s
  evaluation_interval: 15s

rule_files:
  - "$(ConvertTo-ForwardSlash $alertRules)"

scrape_configs:
  - job_name: trans-dic1-backend
    metrics_path: /actuator/prometheus
    authorization:
      type: Bearer
      credentials_file: "$(ConvertTo-ForwardSlash $tokenFile)"
    static_configs:
      - targets: ["127.0.0.1:$ApiPort"]

  - job_name: prometheus
    static_configs:
      - targets: ["127.0.0.1:$PrometheusPort"]
"@, $utf8)

    [System.IO.File]::WriteAllText((Join-Path $provisioning 'datasources\datasources.yml'), @"
# Généré par scripts/run-observability-native.ps1 : voir observability/grafana/provisioning/datasources.
apiVersion: 1

datasources:
  - name: Prometheus
    uid: prometheus
    type: prometheus
    access: proxy
    url: http://127.0.0.1:$PrometheusPort
    isDefault: true
    editable: false
"@, $utf8)

    [System.IO.File]::WriteAllText((Join-Path $provisioning 'dashboards\dashboards.yml'), @"
# Généré par scripts/run-observability-native.ps1 : voir observability/grafana/provisioning/dashboards.
apiVersion: 1

providers:
  - name: trans-dic1
    folder: Trans-DIC1
    type: file
    disableDeletion: true
    allowUiUpdates: false
    options:
      path: "$(ConvertTo-ForwardSlash $dashboardsDirectory)"
"@, $utf8)

    # --- 4. Démarrage ---------------------------------------------------------------------------------
    Write-Host '4/4 Démarrage'
    $prometheusTool = $tools[0]
    $prometheusOut = Join-Path $runDirectory 'prometheus.out.log'
    $prometheusErr = Join-Path $runDirectory 'prometheus.err.log'
    $prometheusArguments = @(
        "--config.file=$prometheusConfig",
        "--storage.tsdb.path=$(Join-Path $runDirectory 'prometheus-data')",
        '--storage.tsdb.retention.time=15d',
        "--web.listen-address=127.0.0.1:$PrometheusPort"
    )
    $prometheus = Start-Process -FilePath (Get-ToolExecutable $prometheusTool) `
        -ArgumentList (($prometheusArguments | ForEach-Object { ConvertTo-QuotedArgument $_ }) -join ' ') `
        -WorkingDirectory (Join-Path $toolsDirectory $prometheusTool.Folder) `
        -RedirectStandardOutput $prometheusOut -RedirectStandardError $prometheusErr -NoNewWindow -PassThru
    $null = $prometheus.Handle
    $started.Add($prometheus)
    Wait-Ready 'Prometheus' "http://127.0.0.1:$PrometheusPort/-/ready" $prometheus @($prometheusOut, $prometheusErr)
    Write-Host "  Prometheus prêt"

    $grafanaTool = $tools[1]
    $grafanaHome = Join-Path $toolsDirectory $grafanaTool.Folder
    $grafanaOut = Join-Path $runDirectory 'grafana.out.log'
    $grafanaErr = Join-Path $runDirectory 'grafana.err.log'
    # Mêmes réglages que le service grafana de docker-compose.yml, plus aucune vérification de mise à jour.
    # Le mot de passe admin n'est appliqué qu'à la création de la base de Grafana (premier démarrage).
    $grafanaEnvironment = @{
        GF_PATHS_DATA                         = (Join-Path $runDirectory 'grafana-data')
        GF_PATHS_LOGS                         = (Join-Path $runDirectory 'grafana-logs')
        GF_PATHS_PLUGINS                      = (Join-Path $runDirectory 'grafana-plugins')
        GF_PATHS_PROVISIONING                 = $provisioning
        GF_SERVER_HTTP_ADDR                   = '127.0.0.1'
        GF_SERVER_HTTP_PORT                   = "$GrafanaPort"
        GF_SECURITY_ADMIN_PASSWORD            = $grafanaPassword
        GF_USERS_ALLOW_SIGN_UP                = 'false'
        GF_ANALYTICS_REPORTING_ENABLED        = 'false'
        GF_ANALYTICS_CHECK_FOR_UPDATES        = 'false'
        GF_ANALYTICS_CHECK_FOR_PLUGIN_UPDATES = 'false'
    }
    # Sous Windows, Grafana ne crée pas ces dossiers lui-même (sa base SQLite échoue sinon).
    foreach ($name in @('GF_PATHS_DATA', 'GF_PATHS_LOGS', 'GF_PATHS_PLUGINS')) {
        New-Item -ItemType Directory -Force -Path $grafanaEnvironment[$name] | Out-Null
    }
    foreach ($entry in $grafanaEnvironment.GetEnumerator()) { Set-ProcessEnvironment $entry.Key ([string]$entry.Value) }
    $grafanaArguments = @('server', '--homepath', $grafanaHome)
    $grafana = Start-Process -FilePath (Get-ToolExecutable $grafanaTool) `
        -ArgumentList (($grafanaArguments | ForEach-Object { ConvertTo-QuotedArgument $_ }) -join ' ') `
        -WorkingDirectory $grafanaHome `
        -RedirectStandardOutput $grafanaOut -RedirectStandardError $grafanaErr -NoNewWindow -PassThru
    $null = $grafana.Handle
    $started.Add($grafana)
    Restore-ProcessEnvironment
    Wait-Ready 'Grafana' "http://127.0.0.1:$GrafanaPort/api/health" $grafana @($grafanaOut, $grafanaErr) 180
    Write-Host "  Grafana prêt"

    # Première collecte : Prometheus relève le backend toutes les 15 s. Lecture en UTF-8 : Windows PowerShell 5.1
    # décoderait sinon la réponse (sans charset) en Latin-1 et abîmerait les accents des messages d'erreur.
    $targetState = 'inconnu'
    $deadline = (Get-Date).AddSeconds(40)
    $client = New-Object System.Net.WebClient
    $client.Proxy = $null
    $client.Encoding = [System.Text.Encoding]::UTF8
    while ((Get-Date) -lt $deadline) {
        try {
            $targets = $client.DownloadString("http://127.0.0.1:$PrometheusPort/api/v1/targets?scrapePool=trans-dic1-backend") | ConvertFrom-Json
            $active = @($targets.data.activeTargets)
            if ($active.Count -gt 0 -and $active[0].health -ne 'unknown') {
                $targetState = $active[0].health
                if ($targetState -ne 'up' -and $active[0].lastError) { $targetState += " ($($active[0].lastError))" }
                break
            }
        }
        catch { }
        Start-Sleep -Seconds 2
    }

    Write-Host ''
    Write-Host 'Supervision de la plateforme démarrée (Ctrl+C pour tout arrêter) :' -ForegroundColor Green
    Write-Host "  Grafana     http://localhost:$GrafanaPort  (compte admin, mot de passe GRAFANA_ADMIN_PASSWORD de .env)"
    Write-Host "              tableau : Dashboards > Trans-DIC1 > Trans-DIC1 — Santé de la plateforme"
    Write-Host "  Prometheus  http://localhost:$PrometheusPort  (Status > Targets, Alerts)"
    Write-Host "  Collecte du backend (port $ApiPort) : $targetState"
    Write-Host "  Journaux : $runDirectory"

    while ($true) {
        foreach ($process in $started) {
            if ($process.HasExited) {
                Write-LogTail @($prometheusOut, $prometheusErr, $grafanaOut, $grafanaErr) 20
                throw "Un processus s'est arrêté (PID $($process.Id), code $($process.ExitCode))."
            }
        }
        Start-Sleep -Seconds 2
    }
}
finally {
    Restore-ProcessEnvironment
    foreach ($process in $started) {
        if (-not $process.HasExited) {
            Stop-Process -Id $process.Id -Force -ErrorAction SilentlyContinue
            $null = $process.WaitForExit(10000)
        }
    }
    if ($started.Count -gt 0) { Write-Host 'Prometheus et Grafana arrêtés.' }
}
