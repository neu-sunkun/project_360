#requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$FrontendRepository,
    [switch]$SkipBuild,
    [switch]$InboxRabbit,
    [switch]$CutoverFromNode,
    [switch]$WorkflowCasesOnly,
    [string]$BackupDirectory
)
$ErrorActionPreference = 'Stop'
$activeJwtBridge=@(& docker ps -q --filter 'label=com.docker.compose.project=workflow_jwt_local_proxy')
if($LASTEXITCODE -ne 0){throw 'Cannot inspect the current local application runtime. No containers changed.'}
if($activeJwtBridge.Count){throw 'Local JWT workloads are active in kind-workflow-jwt-local. Follow the Source local JWT runbook for updates or coordinated rollback; this legacy Compose helper cannot replace them. No containers changed.'}
if ($WorkflowCasesOnly -and !$InboxRabbit) { throw 'WorkflowCasesOnly requires -InboxRabbit so the shared inbox client gate is retained.' }
$apiRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$frontendRoot = (Resolve-Path -LiteralPath $FrontendRepository).Path
$branch = (& git -C $apiRoot branch --show-current).Trim()
if ($LASTEXITCODE -ne 0 -or $branch -ne 'dev') { throw "Expected API branch dev, found '$branch'. No containers changed." }
function Invoke-Docker([string[]]$DockerArgs) {
    & docker @DockerArgs
    if ($LASTEXITCODE -ne 0) { throw "Docker operation failed: $($DockerArgs[0])" }
}
$compose = @('compose','-p','workbench_gateway_api','--project-directory',$apiRoot)
$localEnv = Join-Path $frontendRoot 'deployment/local.env'
if (!(Test-Path -LiteralPath $localEnv -PathType Leaf)) { throw 'Existing frontend deployment/local.env is required for server credential paths.' }
$compose += @('--env-file',$localEnv)
$lanEnv = Join-Path $frontendRoot 'deployment/lan.env'
$lanEnabled = Test-Path -LiteralPath $lanEnv -PathType Leaf
if ($lanEnabled) { $compose += @('--env-file',$lanEnv) }
$compose += @('-f',(Join-Path $apiRoot 'docker-compose.yml'),'-f',(Join-Path $apiRoot 'compose/compose.local.yml'))
if ($lanEnabled) { $compose += @('-f',(Join-Path $apiRoot 'compose/compose.lan.yml')) }
if ($InboxRabbit) {
    if (!(Test-Path -LiteralPath (Join-Path $apiRoot '.local/inbox-rabbitmq/service.key'))) {
        throw 'Initialize and deploy services/notification_inbox_service before enabling this client override.'
    }
    $compose += @('-f',(Join-Path $apiRoot 'compose/compose.inbox-rabbitmq.yml'))
}
Invoke-Docker ($compose + @('config','--quiet'))
# Build and validate before stopping either old writer.
if (!$SkipBuild) { Invoke-Docker ($compose + @('build','api')) }
# Additive, idempotent schema step completes before any serving container is replaced.
Invoke-Docker ($compose + @('run','--rm','--no-deps','--entrypoint','java','api',
    '-Dloader.main=com.workbench.tools.MigrateWorkflowWatches','-cp','/app/backend.jar',
    'org.springframework.boot.loader.launch.PropertiesLauncher'))
if ($InboxRabbit) {
    Invoke-Docker ($compose + @('run','--rm','--no-deps','--entrypoint','java','api',
        '-Dloader.main=com.workbench.tools.MigrateInboxRabbit','-cp','/app/backend.jar',
        'org.springframework.boot.loader.launch.PropertiesLauncher'))
}
# CARS outbox DDL/grants are a separate DBA step; fail before replacement if unavailable.
$clientGate = $compose + @('run','--rm','--no-deps','--entrypoint','java','api',
    '-Dloader.main=com.workbench.tools.MigrateClientNotifications','-cp','/app/backend.jar',
    'org.springframework.boot.loader.launch.PropertiesLauncher')
if ($WorkflowCasesOnly) { $clientGate += '--workflow-cases-only' }
Invoke-Docker $clientGate
$ids = @(& docker ps -aq --filter 'label=com.docker.compose.project=workbench_appshell')
if ($LASTEXITCODE -ne 0) { throw 'Cannot inventory existing Workbench containers.' }
$legacy = @()
if ($ids.Count) {
    $raw = & docker inspect @ids
    if ($LASTEXITCODE -ne 0) { throw 'Cannot inspect existing Workbench containers.' }
    $legacy = @($raw | ConvertFrom-Json | Where-Object {
        $_.State.Running -and $_.Config.Labels.'com.docker.compose.service' -in @('backend','pif-service')
    })
}
if ($legacy.Count -and !$CutoverFromNode) { throw 'Node/PIF writers are running. First cutover requires -CutoverFromNode and a recorded rollback image/data backup.' }
if ($legacy.Count -and (!$BackupDirectory -or !(Test-Path -LiteralPath $BackupDirectory -PathType Container))) {
    throw 'First cutover requires an existing private -BackupDirectory for the final PIF snapshot.'
}
$stopped = @()
try {
    if ($legacy.Count) {
        # A refresh may have only the legacy PIF container left, with Java already active.
        # Preserve its shared volume before any writer can flush state during shutdown.
        $snapshot = @(& docker ps -q --filter 'label=com.docker.compose.project=workbench_gateway_api' --filter 'label=com.docker.compose.service=api')
        if ($LASTEXITCODE -ne 0) { throw 'Cannot find the active Java API for the PIF snapshot.' }
        if ($snapshot.Count) {
            $before = Join-Path (Resolve-Path -LiteralPath $BackupDirectory).Path ('pif-data-before-stop-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
            Invoke-Docker @('cp',"$($snapshot[0]):/app/pif-data",$before)
        }
    }
    foreach ($container in $legacy) {
        Invoke-Docker @('stop',$container.Id)
        $stopped += $container.Id
    }
    $oldApi = @($legacy | Where-Object { $_.Config.Labels.'com.docker.compose.service' -eq 'backend' })
    if ($oldApi.Count) {
        $pifBackup = Join-Path (Resolve-Path -LiteralPath $BackupDirectory).Path ('pif-data-final-' + (Get-Date -Format 'yyyyMMdd-HHmmss'))
        Invoke-Docker @('cp',"$($oldApi[0].Id):/app/pif-data",$pifBackup)
    }
    Invoke-Docker ($compose + @('up','-d','--no-deps','--no-build','--force-recreate','--wait','--wait-timeout','120','api'))
    foreach ($url in @('http://localhost:4000/health','http://localhost:4000/ready','http://localhost:5173/ui/cases/manifest.json')) {
        if ((Invoke-WebRequest -UseBasicParsing -Uri $url -TimeoutSec 30).StatusCode -ne 200) { throw "API cutover probe failed: $url" }
    }
} catch {
    # Retained containers preserve their exact original environment, mounts and image.
    & docker @($compose + @('stop','api')) | Out-Null
    if ($stopped.Count) { & docker start @stopped | Out-Null }
    throw
}
Write-Output 'Java API is healthy on port4000 with backend DNS alias. Old Node/PIF containers are retained stopped for rollback.'
Write-Output 'UI, infrastructure, Source/Case/Notification stacks, LAN registry/TLS and named volumes were not recreated.'
