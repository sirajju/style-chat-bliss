# Install the two isolated Bliss N0 benchmark release APKs, never the regular Bliss app.
[CmdletBinding()]
param(
    [string]$Revision,
    [string]$Serial,
    [switch]$Wait,
    [switch]$DownloadOnly,
    [string]$OutputRoot = (Join-Path $HOME 'Downloads\Bliss-N0')
)
$ErrorActionPreference = 'Stop'
$repo = 'sirajju/style-chat-bliss'
$clients = @(
    @{ Key='capacitor'; Workflow='n0-capacitor.yml'; Artifact='bliss-n0-capacitor-release-unsigned'; Package='app.bliss.messenger.benchmark' },
    @{ Key='compose'; Workflow='native-prototype.yml'; Artifact='bliss-n0-compose-prototype-release-apk'; Package='app.bliss.messenger.prototype' }
)
function Invoke-Checked {
    param([string]$Exe, [string[]]$Arguments)
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Exe exited with code $LASTEXITCODE" }
}
function Get-Runs {
    param([string]$Workflow)
    $raw = Invoke-Checked -Exe 'gh' -Arguments @('run','list','-R',$repo,'-w',$Workflow,'-b','development','--limit','50','--json','databaseId,headSha,status,conclusion,createdAt')
    # Windows PowerShell 5.1 can emit a JSON array as one pipeline object.
    # Parse first, then explicitly enumerate individual run records.
    $json = ($raw -join "`n").Trim()
    if (-not $json.StartsWith('[') -or -not $json.EndsWith(']')) {
        throw "Expected a JSON run array from gh for $Workflow."
    }
    $parsed = ConvertFrom-Json -InputObject $json
    foreach ($row in $parsed) {
        if ($null -eq $row -or -not $row.PSObject.Properties['headSha'] -or
            -not $row.PSObject.Properties['databaseId'] -or
            -not $row.PSObject.Properties['status'] -or
            -not $row.PSObject.Properties['conclusion'] -or
            -not $row.PSObject.Properties['createdAt'] -or
            [string]$row.headSha -notmatch '^[a-fA-F0-9]{40}$') {
            throw "Invalid workflow run record from gh for $Workflow."
        }
        Write-Output $row
    }
}
if (-not (Get-Command gh -ErrorAction SilentlyContinue)) { throw 'Install GitHub CLI on this Windows computer: winget install --id GitHub.cli' }
Invoke-Checked -Exe 'gh' -Arguments @('auth','status','-h','github.com')
if ($Revision -and $Revision -notmatch '^[a-fA-F0-9]{7,40}$') { throw 'Revision must be a Git commit SHA (7–40 hex characters).' }
if ($Wait -and -not $Revision) { throw '-Wait requires -Revision so it cannot silently select an older build.' }
$deadline = (Get-Date).AddMinutes(15)
do {
    $capRuns = @(Get-Runs $clients[0].Workflow)
    $composeRuns = @(Get-Runs $clients[1].Workflow)
    if ($Revision) {
        $revisionShas = @(
            foreach ($row in ($capRuns + $composeRuns)) {
                if ([string]$row.headSha -like "$Revision*") { [string]$row.headSha }
            }
        ) | Sort-Object -Unique
        $revisionShas = @($revisionShas)
        if ($revisionShas.Count -gt 1) { throw 'Ambiguous SHA; use the complete revision.' }
        $sha = if ($revisionShas.Count -eq 1) { $revisionShas[0] } else { $null }
        $cap = $capRuns | Where-Object { $_.headSha -eq $sha } | Sort-Object createdAt -Descending | Select-Object -First 1
        $compose = $composeRuns | Where-Object { $_.headSha -eq $sha } | Sort-Object createdAt -Descending | Select-Object -First 1
        if ($cap -and $cap.status -eq 'completed' -and $cap.conclusion -ne 'success') { throw "Capacitor CI $($cap.databaseId) ended: $($cap.conclusion)" }
        if ($compose -and $compose.status -eq 'completed' -and $compose.conclusion -ne 'success') { throw "Compose CI $($compose.databaseId) ended: $($compose.conclusion)" }
        if ($cap -and $compose -and $cap.conclusion -eq 'success' -and $compose.conclusion -eq 'success') { break }
        if (-not $Wait -or (Get-Date) -ge $deadline) { throw "No successful matching APK pair for $Revision. Check Actions or retry with -Wait." }
        Write-Host "Waiting for both APK workflows for $Revision..."
        Start-Sleep -Seconds 15
    } else {
        $cap = $null; $compose = $null
        foreach ($candidate in @($capRuns | Where-Object { $_.conclusion -eq 'success' } | Sort-Object createdAt -Descending)) {
            $peer = $composeRuns | Where-Object { $_.headSha -eq $candidate.headSha -and $_.conclusion -eq 'success' } | Sort-Object createdAt -Descending | Select-Object -First 1
            if ($peer) { $cap=$candidate; $compose=$peer; break }
        }
        if (-not $cap -or -not $compose) { throw 'No successful same-commit APK pair found in the last 50 runs.' }
        $sha=$cap.headSha
        Write-Host "Using newest successful matching pair, not necessarily the current branch head."
        break
    }
} while ($true)
if (-not $sha -or $cap.headSha -ne $compose.headSha -or $cap.headSha -ne $sha) { throw 'Artifact revision mismatch.' }
Write-Host "Matched revision: $sha"
Write-Host "Capacitor run: $($cap.databaseId); Compose run: $($compose.databaseId)"
$stamp=Get-Date -Format 'yyyyMMdd-HHmmss-fff'
$root=Join-Path $OutputRoot "$($sha.Substring(0,12))-$stamp"
New-Item -ItemType Directory -Path $root -Force | Out-Null
$runs=@($cap,$compose)
for ($i=0; $i -lt $clients.Count; $i++) {
    $client=$clients[$i]
    $dir=Join-Path $root $client.Key
    New-Item -ItemType Directory -Path $dir | Out-Null
    Invoke-Checked -Exe 'gh' -Arguments @('run','download',[string]$runs[$i].databaseId,'-R',$repo,'-n',$client.Artifact,'-D',$dir)
    $apks=@(Get-ChildItem -Path $dir -Recurse -File -Filter '*.apk')
    if ($apks.Count -ne 1) { throw "Expected exactly one APK in $dir" }
    $client.Input=$apks[0].FullName
    $manifest=Join-Path $dir 'n0-build.json'
    if (Test-Path $manifest) {
        $meta=Get-Content $manifest -Raw | ConvertFrom-Json
        $rawHash=(Get-FileHash -Algorithm SHA256 -LiteralPath $client.Input).Hash.ToLowerInvariant()
        if ($meta.commit -ne $sha -or $meta.package -ne $client.Package -or $meta.sha256 -ne $rawHash) { throw "Build manifest mismatch for $($client.Key)" }
    } else {
        Write-Warning "Older artifact: no per-APK manifest; workflow revision verified, SHA recorded locally."
    }
    $client.RawHash=(Get-FileHash -Algorithm SHA256 -LiteralPath $client.Input).Hash.ToLowerInvariant()
}
$metadata=[ordered]@{ commit=$sha; capacitorRun=$cap.databaseId; composeRun=$compose.databaseId; artifacts=@($clients | ForEach-Object { @{ client=$_.Key; package=$_.Package; rawSha256=$_.RawHash; rawApk=$_.Input } }) }
$metadata | ConvertTo-Json -Depth 5 | Set-Content -Encoding utf8 (Join-Path $root 'provenance.json')
if ($DownloadOnly) { Write-Host "Downloaded (may be unsigned): $root"; return }

# Locate local signing tools. Benchmark-only key is kept across future installs.
$sdk=@($env:ANDROID_HOME,$env:ANDROID_SDK_ROOT,(Join-Path $env:LOCALAPPDATA 'Android\Sdk')) | Where-Object { $_ -and (Test-Path (Join-Path $_ 'build-tools')) } | Select-Object -First 1
if (-not $sdk) { throw 'Android SDK build-tools not found. Set ANDROID_HOME or install Build-Tools 35+ via Android Studio SDK Manager.' }
$build=Get-ChildItem (Join-Path $sdk 'build-tools') -Directory | Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' -and [version]$_.Name -ge [version]'35.0.0' -and (Test-Path (Join-Path $_.FullName 'apksigner.bat')) -and (Test-Path (Join-Path $_.FullName 'zipalign.exe')) -and (Test-Path (Join-Path $_.FullName 'aapt.exe')) } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
if (-not $build) { throw 'Android SDK Build-Tools 35+ with apksigner, zipalign and aapt are required.' }
$adbCommand=Get-Command adb -ErrorAction SilentlyContinue
$adb=if ($adbCommand) { $adbCommand.Source } else { Join-Path $sdk 'platform-tools\adb.exe' }
if (-not (Test-Path $adb)) { throw 'ADB not found. Install Android SDK Platform-Tools.' }
$keytoolCommand=Get-Command keytool -ErrorAction SilentlyContinue
$keytool=if ($keytoolCommand) { $keytoolCommand.Source } else { $null }
if (-not $keytool) {
    $homes=@($env:JAVA_HOME,(Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'))
    foreach ($javaHome in $homes) {
        if ($javaHome -and (Test-Path (Join-Path $javaHome 'bin\keytool.exe'))) {
            $keytool=Join-Path $javaHome 'bin\keytool.exe'
            $env:JAVA_HOME=$javaHome
            break
        }
    }
}
if (-not $keytool) { throw 'JDK keytool not found. Set JAVA_HOME to your JDK or Android Studio JBR.' }
$apksigner=Join-Path $build.FullName 'apksigner.bat'
$zipalign=Join-Path $build.FullName 'zipalign.exe'
$aapt=Join-Path $build.FullName 'aapt.exe'
$devices=@(Invoke-Checked -Exe $adb -Arguments @('devices') | Where-Object { $_ -match '^\S+\s+device\s*$' } | ForEach-Object { ($_ -split '\s+')[0] })
if (-not $Serial) {
    if ($devices.Count -ne 1) { throw 'Connect/authorize exactly one ADB device, or pass -Serial from adb devices.' }
    $Serial=$devices[0]
}
if ($Serial -notin $devices) { throw "Device $Serial is not authorized/online." }
# Validate both raw package IDs before doing any installation.
function Assert-Package {
    param([string]$APK,[string]$Expected)
    $badging=Invoke-Checked -Exe $aapt -Arguments @('dump','badging',$APK) | Out-String
    $match=[regex]::Match($badging,"(?m)^package: name='([^']+)'")
    if (-not $match.Success -or $match.Groups[1].Value -ne $Expected) { throw "Refusing unexpected package in $APK" }
}
foreach ($client in $clients) { Assert-Package -APK $client.Input -Expected $client.Package }
$keyDir=Join-Path $HOME '.android'
New-Item -ItemType Directory -Path $keyDir -Force | Out-Null
$key=Join-Path $keyDir 'bliss-n0-benchmark.jks'
$alias='bliss-n0-test'
if (-not (Test-Path $key)) {
    Invoke-Checked -Exe $keytool -Arguments @('-genkeypair','-keystore',$key,'-storetype','JKS','-storepass','android','-keypass','android','-alias',$alias,'-keyalg','RSA','-keysize','2048','-validity','10000','-dname','CN=Bliss N0 Local Test')
}
foreach ($client in $clients) {
    $aligned=Join-Path $root ($client.Key+'-aligned.apk')
    $signed=Join-Path $root ("bliss-n0-"+$client.Key+".apk")
    # Both APKs are re-signed, including earlier CI debug-signed Compose artifacts.
    Invoke-Checked -Exe $zipalign -Arguments @('-P','16','-f','4',$client.Input,$aligned)
    Invoke-Checked -Exe $apksigner -Arguments @('sign','--ks',$key,'--ks-key-alias',$alias,'--ks-pass','pass:android','--key-pass','pass:android','--out',$signed,$aligned)
    Invoke-Checked -Exe $apksigner -Arguments @('verify','--verbose','--print-certs',$signed)
    Invoke-Checked -Exe $zipalign -Arguments @('-c','-P','16','4',$signed)
    Assert-Package -APK $signed -Expected $client.Package
    $client.Signed=$signed
}
# No automatic uninstall, no production package, no downgrade flag.
foreach ($client in $clients) {
    Write-Host "Installing $($client.Package) on $Serial"
    Invoke-Checked -Exe $adb -Arguments @('-s',$Serial,'install','-r',$client.Signed)
}
foreach ($client in $clients) { Invoke-Checked -Exe $adb -Arguments @('-s',$Serial,'shell','pm','path',$client.Package) }
Write-Host "Both isolated N0 APKs installed from $sha. Keep $key for future test upgrades."
Write-Host "Saved APKs and provenance: $root"
