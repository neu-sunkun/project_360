#requires -Version 7.0
# Run the deployment script against synthetic containers and stubbed commands.
# No Docker daemon, HTTP service, credentials, certificate or live registry is used.
$ErrorActionPreference = 'Stop'
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$fixtureRoot = Join-Path $repoRoot ('.local/ui-deploy-test-' + [guid]::NewGuid().ToString('N'))
$fixtureDeployment = Join-Path $fixtureRoot 'local-deployment'
New-Item -ItemType Directory -Path $fixtureDeployment | Out-Null
Copy-Item -LiteralPath (Join-Path $repoRoot 'local-deployment/deploy-local.ps1') -Destination $fixtureDeployment
[System.IO.File]::WriteAllText((Join-Path $fixtureRoot 'docker-compose.yml'), "services: {}`n")
[System.IO.File]::WriteAllText((Join-Path $fixtureDeployment 'compose.local.yml'), "services: {}`n")
[System.IO.File]::WriteAllText((Join-Path $fixtureDeployment 'compose.lan.yml'), "services: {}`n")
# Any implicit registry/certificate refresh must fail the test.
[System.IO.File]::WriteAllText((Join-Path $fixtureDeployment 'setup-lan.ps1'), "throw 'UI deployment must not refresh LAN configuration'`n")
$tls = Join-Path $fixtureRoot 'tls'
New-Item -ItemType Directory -Path $tls | Out-Null
$registry = Join-Path $fixtureRoot 'modules.json'
[System.IO.File]::WriteAllText($registry, '{"modules":[{"key":"cases","label":"Workbench"}]}')
[System.IO.File]::WriteAllText((Join-Path $tls 'server.key'), 'synthetic fixture, not a key')
$fixtureSettings = Join-Path $fixtureRoot 'deployment'
New-Item -ItemType Directory -Path $fixtureSettings | Out-Null
$lanEnv = Join-Path $fixtureSettings 'lan.env'
# Deliberately use the legacy format: no LAN_MODULES_SOURCE.
[System.IO.File]::WriteAllText($lanEnv, "LAN_IP=192.0.2.10`nLAN_PUBLIC_ORIGIN=https://192.0.2.10:5443`nLAN_CERT_DIRECTORY=$tls`nLAN_MODULES_FILE=$registry`n")
$before = @{}
foreach ($file in @($registry,$lanEnv,(Join-Path $tls 'server.key'))) { $before[$file] = (Get-FileHash -LiteralPath $file).Hash }
$global:uiDeploymentFixtureCalls = [System.Collections.Generic.List[object]]::new()
$global:uiDeploymentFixtureBranch = 'feature/workbench_ui_update'
$global:uiDeploymentFixtureRevision = 'a' * 40
$global:uiDeploymentFixtureGitExitCode = 0
$global:uiDeploymentFixtureBranchAfterBuild = $null
$global:uiDeploymentFixtureHttpCalls = [System.Collections.Generic.List[string]]::new()
$global:uiDeploymentFixtureHttpFailures = @{}
$global:uiDeploymentFixtureSleepCalls = [System.Collections.Generic.List[int]]::new()
$names = @('postgres','search-db','flowable','redis','keycloak','backend','pif-service','reporting-service','frontend','mfe-cases','mfe-client360','mfe-inhousesystems','mfe-mastersearch','mfe-reporting','pif-ui')
$global:uiDeploymentFixtureContainers = @($names | ForEach-Object {
    [pscustomobject]@{
        Id = "fixture-$_"
        State = @{ Running = ($_ -ne 'pif-ui') }
        Config = @{ Labels = @{ 'com.docker.compose.service' = $_ } }
        NetworkSettings = @{ Ports = @{} }
    }
})
function git {
    param([Parameter(ValueFromRemainingArguments)][string[]]$GitArgs)
    $global:LASTEXITCODE = $global:uiDeploymentFixtureGitExitCode
    if ('rev-parse' -in $GitArgs) { $global:uiDeploymentFixtureRevision } else { $global:uiDeploymentFixtureBranch }
}
function docker {
    param([Parameter(ValueFromRemainingArguments)][string[]]$DockerArgs)
    $global:uiDeploymentFixtureCalls.Add(@($DockerArgs))
    $global:LASTEXITCODE = 0
    if ($DockerArgs[0] -eq 'compose' -and 'build' -in $DockerArgs -and $global:uiDeploymentFixtureBranchAfterBuild) {
        $global:uiDeploymentFixtureBranch = $global:uiDeploymentFixtureBranchAfterBuild
        $global:uiDeploymentFixtureRevision = 'b' * 40
    }
    if ($DockerArgs[0] -eq 'ps') { 'fixture-container' }
    elseif ($DockerArgs[0] -eq 'inspect') { ConvertTo-Json -InputObject $global:uiDeploymentFixtureContainers -Depth 10 }
}
function Invoke-WebRequest {
    param($Uri,$TimeoutSec,[switch]$UseBasicParsing,[switch]$SkipHttpErrorCheck)
    $global:uiDeploymentFixtureHttpCalls.Add([string]$Uri)
    if ($global:uiDeploymentFixtureHttpFailures.ContainsKey([string]$Uri) -and $global:uiDeploymentFixtureHttpFailures[[string]$Uri] -ne 0) {
        if ($global:uiDeploymentFixtureHttpFailures[[string]$Uri] -gt 0) { $global:uiDeploymentFixtureHttpFailures[[string]$Uri]-- }
        $response = [System.Net.Http.HttpResponseMessage]::new([System.Net.HttpStatusCode]::ServiceUnavailable)
        throw [Microsoft.PowerShell.Commands.HttpResponseException]::new('Synthetic response body must not leak', $response)
    }
    if ($SkipHttpErrorCheck) {
        $global:uiDeploymentReadinessReads++
        $upstreams = if ($global:uiDeploymentReadinessRegression -and $global:uiDeploymentReadinessReads -gt 1) { @{workflow='down';hr='down'} } else { @{workflow='down';hr='up'} }
        return [pscustomobject]@{StatusCode=503;Content=(@{upstreams=$upstreams}|ConvertTo-Json -Compress)}
    }
    [pscustomobject]@{ StatusCode = 200 }
}
function Start-Sleep {
    param([int]$Seconds)
    $global:uiDeploymentFixtureSleepCalls.Add($Seconds)
}
function Assert-True([bool]$condition,[string]$message) {
    if (!$condition) { throw $message }
}
$scriptPath = Join-Path $fixtureDeployment 'deploy-local.ps1'
foreach ($branch in @('dev','main','feature/other','')) {
    $global:uiDeploymentFixtureCalls.Clear()
    $global:uiDeploymentFixtureBranch = $branch
    & $scriptPath -Services frontend -SkipBuild | Out-Null
    Assert-True (@($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'compose' -and 'up' -in $_ }).Count -eq 1) 'Any local branch or detached checkout may deploy'
}
$global:uiDeploymentFixtureCalls.Clear()
$global:uiDeploymentFixtureGitExitCode = 1
$rejected = $false
try { & $scriptPath -Services frontend -SkipBuild } catch {
    if ($_.Exception.Message -ne 'Cannot identify the local checkout revision. No containers changed.') { throw }
    $rejected = $true
}
Assert-True $rejected 'Failed Git lookup must reject deployment'
Assert-True ($global:uiDeploymentFixtureCalls.Count -eq 0) 'Failed Git lookup must precede Docker calls'
$global:uiDeploymentFixtureGitExitCode = 0
Write-Output 'PASS local branches and detached checkout allowed; failed Git lookup rejected before side effects'
foreach ($service in @('backend','api','pif-service','reporting-service')) {
    $global:uiDeploymentFixtureCalls.Clear()
    $rejected = $false
    try { & $scriptPath -Services @($service) -SkipBuild } catch {
        if ($_.Exception.Message -notlike 'Only application services may be replaced:*') { throw }
        $rejected = $true
    }
    Assert-True $rejected "API service $service must be rejected"
    Assert-True ($global:uiDeploymentFixtureCalls.Count -eq 0) 'Invalid services must be rejected before Docker calls'
}
Write-Output 'PASS API service rejection before side effects'
$global:uiDeploymentFixtureCalls.Clear()
& $scriptPath -Services @('frontend','mfe-cases') -SkipBuild -RemoveObsoleteContainers | Out-Null
$up = @($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'compose' -and 'up' -in $_ })
Assert-True ($up.Count -eq 1) 'Expected one selected UI replacement'
Assert-True (($up[0][-2..-1] -join ',') -eq 'frontend,mfe-cases') 'Only the selected UIs may be replaced'
Assert-True ('--no-deps' -in $up[0]) 'UI replacement must not recreate dependencies'
foreach ($call in $global:uiDeploymentFixtureCalls) {
    if ($call[0] -in @('stop','rm')) {
        Assert-True ('fixture-backend' -notin $call -and 'fixture-pif-service' -notin $call -and 'fixture-reporting-service' -notin $call) 'API containers must never be retired'
    }
}
$cleanup = @($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'rm' })
Assert-True ($cleanup.Count -eq 1 -and $cleanup[0][-1] -eq 'fixture-pif-ui') 'Cleanup must be restricted to the obsolete UI allowlist'
foreach ($file in $before.Keys) { Assert-True ((Get-FileHash -LiteralPath $file).Hash -eq $before[$file]) 'LAN settings/registry/TLS must remain unchanged' }
Write-Output 'PASS selected UI replacement, API preservation and legacy LAN byte preservation'
$global:uiDeploymentFixtureCalls.Clear()
$global:uiDeploymentFixtureBranchAfterBuild = 'dev'
$rejected = $false
try { & $scriptPath -Services frontend } catch {
    if ($_.Exception.Message -notlike 'Checkout revision changed during deployment. No containers changed.') { throw }
    $rejected = $true
}
Assert-True $rejected 'A branch change during build must reject replacement'
$builds = @($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'compose' -and 'build' -in $_ })
Assert-True ($builds.Count -eq 1) 'Branch-change test must reach the build'
foreach ($call in $global:uiDeploymentFixtureCalls) {
    Assert-True ($call[0] -notin @('stop','rm') -and !($call[0] -eq 'compose' -and 'up' -in $call)) 'Branch change must prevent container mutation'
}
$global:uiDeploymentFixtureBranch = 'feature/workbench_ui_update'
$global:uiDeploymentFixtureRevision = 'a' * 40
$global:uiDeploymentFixtureBranchAfterBuild = $null
Write-Output 'PASS branch changed during build prevents container replacement'
$casesPreflightUrl = 'http://localhost:4000/ui/cases/manifest.json'
$casesDeploymentUrl = 'http://localhost:5173/ui/cases/manifest.json'
foreach ($failedUrl in @('http://localhost:4000/ready', $casesPreflightUrl)) {
    $global:uiDeploymentFixtureCalls.Clear()
    $global:uiDeploymentFixtureHttpCalls.Clear()
    $global:uiDeploymentFixtureSleepCalls.Clear()
    $global:uiDeploymentFixtureHttpFailures = @{ $failedUrl = -1 }
    $rejected = $false
    try { & $scriptPath -Services frontend } catch {
        Assert-True ($_.Exception.Message.Contains("Preflight probe failed: $failedUrl (HTTP 503 after 3 attempts)")) 'Failure must name its stage, URL and HTTP status'
        Assert-True ($_.Exception.Message.Contains('No UI containers changed.')) 'Preflight must explain that UI containers are unchanged'
        Assert-True (!$_.Exception.Message.Contains('Synthetic response body')) 'Response bodies must not leak through probe errors'
        $rejected = $true
    }
    Assert-True $rejected 'Unavailable required integration must reject deployment'
    Assert-True (@($global:uiDeploymentFixtureHttpCalls | Where-Object { $_ -eq $failedUrl }).Count -eq 3) 'Probe retries must be bounded'
    Assert-True ($global:uiDeploymentFixtureSleepCalls.Count -eq 2) 'Retries must pause between attempts'
    foreach ($call in $global:uiDeploymentFixtureCalls) {
        Assert-True ($call[0] -notin @('stop','rm') -and !($call[0] -eq 'compose' -and @('build','up' | Where-Object { $_ -in $call }).Count)) 'Failed preflight must prevent builds and container changes'
    }
}
Write-Output 'PASS API/Cases preflight failures identify endpoint/status before build or replacement'
$global:uiDeploymentFixtureCalls.Clear()
$global:uiDeploymentFixtureHttpCalls.Clear()
$global:uiDeploymentFixtureHttpFailures = @{ $casesPreflightUrl = 1 }
& $scriptPath -Services frontend -SkipBuild | Out-Null
Assert-True (@($global:uiDeploymentFixtureHttpCalls | Where-Object { $_ -eq $casesPreflightUrl }).Count -eq 2) 'Transient failure should recover on retry'
Assert-True (@($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'compose' -and 'up' -in $_ }).Count -eq 1) 'Recovered preflight should allow deployment'
Write-Output 'PASS transient integration failure retries successfully'
$global:uiDeploymentFixtureCalls.Clear()
$global:uiDeploymentFixtureHttpCalls.Clear()
$global:uiDeploymentFixtureHttpFailures = @{ $casesPreflightUrl = -1 }
& $scriptPath -Services @('frontend','mfe-cases') -SkipBuild | Out-Null
Assert-True ($casesPreflightUrl -notin $global:uiDeploymentFixtureHttpCalls) 'Selected Cases must be allowed to start during its own deployment'
Assert-True ($casesDeploymentUrl -in $global:uiDeploymentFixtureHttpCalls) 'Selected Cases must still pass post-deployment verification'
Write-Output 'PASS selected Cases skips old manifest preflight and verifies its new manifest'
$global:uiDeploymentFixtureCalls.Clear()
$global:uiDeploymentFixtureHttpFailures = @{ $casesDeploymentUrl = -1 }
$rejected = $false
try { & $scriptPath -Services frontend -SkipBuild -RemoveObsoleteContainers -WarningVariable probeWarnings -WarningAction SilentlyContinue } catch {
    Assert-True ($_.Exception.Message.Contains("Deployment probe failed: $casesDeploymentUrl (HTTP 503 after 3 attempts)")) 'Post-deployment failure must identify its endpoint/status'
    $rejected = $true
}
Assert-True $rejected 'Persistent deployment failure must not be ignored'
Assert-True (@($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'compose' -and 'up' -in $_ }).Count -eq 1) 'Post-deployment test must reach replacement'
Assert-True (@($global:uiDeploymentFixtureCalls | Where-Object { $_[0] -eq 'rm' }).Count -eq 0) 'Failed verification must retain obsolete containers'
Assert-True (($probeWarnings -join ' ').Contains('No obsolete containers were stopped or removed.')) 'Warning must describe the actual cutover state'
$global:uiDeploymentFixtureHttpFailures = @{}
Write-Output 'PASS failed post-deployment probe retains obsolete containers and reports actual state'
$global:uiDeploymentReadinessReads = 0
$global:uiDeploymentReadinessRegression = $false
$global:uiDeploymentFixtureHttpCalls.Clear()
& $scriptPath -Services @('frontend','mfe-cdb') -SkipBuild -AllowExistingDegradedUpstreams | Out-Null
Assert-True ($global:uiDeploymentReadinessReads -eq 2) 'Scoped deployment must compare readiness before and after'
Assert-True ('http://localhost:8080/actuator/health' -notin $global:uiDeploymentFixtureHttpCalls) 'Unrelated unavailable services must not be required in scoped mode'
Assert-True ('http://localhost:4014/ready' -in $global:uiDeploymentFixtureHttpCalls) 'CDB deployment must verify its owning service'
$global:uiDeploymentReadinessReads = 0
$global:uiDeploymentReadinessRegression = $true
$rejected = $false
try { & $scriptPath -Services frontend -SkipBuild -AllowExistingDegradedUpstreams -WarningAction SilentlyContinue | Out-Null } catch {
    if ($_.Exception.Message -ne 'Upstream hr regressed during UI deployment.') { throw }
    $rejected = $true
}
Assert-True $rejected 'Scoped mode must reject a newly degraded upstream'
$global:uiDeploymentReadinessRegression = $false
Write-Output 'PASS scoped deployment preserves pre-existing degradation and detects regressions'
$global:uiDeploymentFixtureCalls.Clear()
[System.IO.File]::WriteAllText($lanEnv, "LAN_IP=192.0.2.10`n")
$rejected = $false
try { & $scriptPath -Services frontend -SkipBuild } catch {
    if ($_.Exception.Message -notlike 'Missing * in deployment/lan.env. No containers changed.') { throw }
    $rejected = $true
}
Assert-True $rejected 'Incomplete LAN settings must fail before replacement'
Assert-True ($global:uiDeploymentFixtureCalls.Count -eq 0) 'Incomplete LAN settings must fail before Docker calls'
Write-Output 'PASS incomplete LAN configuration fails before side effects'
Write-Output 'All UI deployment safety checks passed using synthetic fixtures.'
