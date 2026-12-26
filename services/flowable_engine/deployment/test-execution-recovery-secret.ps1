#requires -Version 7.0
$ErrorActionPreference = 'Stop'
$sourceRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$fixtureRoot = Join-Path $sourceRoot ('.local/trust-fixture-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $fixtureRoot -Force | Out-Null
$keyFile = Join-Path $fixtureRoot 'gateway.key'
$fixtureKey = 'fixture-only-execution-recovery-credential-1234567890'
[IO.File]::WriteAllText($keyFile, $fixtureKey)
$helper = Join-Path $PSScriptRoot 'provision-execution-recovery-secret.ps1'
$global:recoveryFixtureCalls = [Collections.Generic.List[object]]::new()
$global:recoveryFixtureSecret = ''
$global:recoveryFixtureFailure = $false
function kubectl {
    param([Parameter(ValueFromRemainingArguments)][string[]]$Arguments)
    $global:recoveryFixtureCalls.Add(@($Arguments))
    if ($global:recoveryFixtureFailure) { $global:LASTEXITCODE = 1; return }
    $global:LASTEXITCODE = 0
    if ('get' -in $Arguments) { $global:recoveryFixtureSecret }
    else { 'secret/fixture-trust created' }
}
function Assert-True([bool]$Condition, [string]$Message) { if (!$Condition) { throw $Message } }
function Assert-Rejected([scriptblock]$Action, [string]$Expected) {
    $rejected = $false
    try { & $Action | Out-Null } catch {
        Assert-True ($_.Exception.Message -like $Expected) 'Unexpected rejection reason'
        $rejected = $true
    }
    Assert-True $rejected 'Unsafe operation was not rejected'
}
function Set-FixtureSecret([string]$Value) {
    $encoded = [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($Value))
    $global:recoveryFixtureSecret = @{data=@{'gateway.key'=$encoded}} | ConvertTo-Json -Compress
}
try {
    $argsForHelper = @{Context='fixture-context'; Namespace='fixture-namespace'; SecretName='fixture-trust'; KeyFile=$keyFile}
    Assert-Rejected { & $helper @argsForHelper -KeyFile (Join-Path $fixtureRoot 'missing.key') } '*Existing gateway key file not found*'
    Assert-True ($global:recoveryFixtureCalls.Count -eq 0) 'Missing file must fail before Kubernetes calls'
    [IO.File]::WriteAllText($keyFile, 'short')
    Assert-Rejected { & $helper @argsForHelper } '*at least 32 characters*'
    Assert-True ($global:recoveryFixtureCalls.Count -eq 0) 'Short key must fail before Kubernetes calls'
    [IO.File]::WriteAllText($keyFile, $fixtureKey)

    $output = (& $helper @argsForHelper) -join "`n"
    Assert-True ($global:recoveryFixtureCalls.Count -eq 2) 'Missing Secret requires one read and one create'
    foreach ($call in $global:recoveryFixtureCalls) {
        Assert-True (($call[0..3] -join '|') -eq '--context|fixture-context|--namespace|fixture-namespace') 'Every Kubernetes call must target the explicit context and namespace'
        Assert-True (($call -join '|') -notlike "*$fixtureKey*") 'Credential value must never appear in process arguments'
    }
    Assert-True ($global:recoveryFixtureCalls[1] -contains "--from-file=gateway.key=$keyFile") 'Upload must use the supplied existing file'
    Assert-True (!$output.Contains($fixtureKey)) 'Output must not reveal the key'
    Write-Output 'PASS missing/short file rejection and explicit-context creation from existing file'

    $global:recoveryFixtureCalls.Clear()
    Set-FixtureSecret $fixtureKey
    $output = (& $helper @argsForHelper) -join "`n"
    Assert-True ($global:recoveryFixtureCalls.Count -eq 1) 'Matching Secret must not be rewritten'
    Assert-True (!$output.Contains($fixtureKey)) 'Matching output must not reveal the key'
    Assert-True ([IO.File]::ReadAllText($keyFile) -ceq $fixtureKey) 'Local key must remain unchanged'
    Write-Output 'PASS matching Secret is a no-op and local key is preserved'

    $global:recoveryFixtureCalls.Clear()
    Set-FixtureSecret 'different-fixture-only-credential-1234567890'
    Assert-Rejected { & $helper @argsForHelper } '*Refusing to overwrite or rotate*'
    Assert-True ($global:recoveryFixtureCalls.Count -eq 1) 'Different key must never trigger a write'
    $global:recoveryFixtureCalls.Clear()
    $global:recoveryFixtureSecret = '{"data":{}}'
    Assert-Rejected { & $helper @argsForHelper } '*has no gateway.key entry*'
    Assert-True ($global:recoveryFixtureCalls.Count -eq 1) 'Missing data key must never trigger a write'
    Write-Output 'PASS different or incomplete existing Secrets are preserved'

    $global:recoveryFixtureCalls.Clear()
    $global:recoveryFixtureSecret = '{invalid-json'
    Assert-Rejected { & $helper @argsForHelper } '*response could not be read*'
    Assert-True ($global:recoveryFixtureCalls.Count -eq 1) 'Malformed response must never trigger a write'
    Write-Output 'PASS malformed Secret response fails closed with a sanitized error'

    $global:recoveryFixtureCalls.Clear()
    $global:recoveryFixtureFailure = $true
    Assert-Rejected { & $helper @argsForHelper } '*Kubernetes operation failed*'
    Assert-True ($global:recoveryFixtureCalls.Count -eq 1) 'Failed read must never trigger a create'
    Write-Output 'PASS Kubernetes failures fail closed without a write'
} finally {
    $resolvedFixture = [IO.Path]::GetFullPath($fixtureRoot)
    $allowedFixture = [IO.Path]::GetFullPath((Join-Path $sourceRoot '.local')) + [IO.Path]::DirectorySeparatorChar
    if (!$resolvedFixture.StartsWith($allowedFixture, [StringComparison]::OrdinalIgnoreCase)) { throw 'Fixture cleanup path is outside Source/.local' }
    Remove-Item -LiteralPath $resolvedFixture -Recurse -Force
    Remove-Item Function:\kubectl -ErrorAction SilentlyContinue
    Remove-Variable recoveryFixtureCalls,recoveryFixtureSecret,recoveryFixtureFailure -Scope Global -ErrorAction SilentlyContinue
}
