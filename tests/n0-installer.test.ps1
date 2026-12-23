# Regression: exercise the actual installer DownloadOnly path with mock GH.
# No GitHub credentials, Android tooling, signing, or real phone required.
$ErrorActionPreference = 'Stop'
$installer = Join-Path (Split-Path $PSScriptRoot -Parent) 'scripts/install-n0-apks.ps1'
$tmp = Join-Path ([IO.Path]::GetTempPath()) ("n0-installer-test-"+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $tmp | Out-Null
$shaA='7bf930b778c1d3b0a8f029936a91da5194100a0b'
$shaB='43a2c7fa5912d23a642d359a8cb043ee10b8a173'
$shaC='aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'
function New-Run([long]$id,[string]$sha,[string]$date,[string]$conclusion='success') {
    [pscustomobject]@{databaseId=$id;headSha=$sha;status='completed';conclusion=$conclusion;createdAt=$date}
}
function global:gh {
    $global:LASTEXITCODE=0
    if ($args[0] -eq 'auth') { return }
    if ($args[0] -eq 'run' -and $args[1] -eq 'list') {
        $idx=[Array]::IndexOf($args,'-w')
        $workflow=$args[$idx+1]
        if ($workflow -eq 'n0-capacitor.yml') { $data=$global:N0FixtureCap }
        elseif ($workflow -eq 'native-prototype.yml') { $data=$global:N0FixtureCompose }
        else { throw "Unexpected workflow $workflow" }
        # Native GH emits JSON text, not PowerShell objects.
        $json=ConvertTo-Json -InputObject @($data) -Depth 5
        foreach ($line in ($json -split "`r?`n")) { Write-Output $line }
        return
    }
    if ($args[0] -eq 'run' -and $args[1] -eq 'download') {
        $id=[long]$args[2]
        $dest=$args[([Array]::IndexOf($args,'-D')+1)]
        $artifact=$args[([Array]::IndexOf($args,'-n')+1)]
        if ($artifact -eq 'bliss-n0-capacitor-release-unsigned') {
            $row=@($global:N0FixtureCap | Where-Object databaseId -eq $id)
            $package='app.bliss.messenger.benchmark'
        } elseif ($artifact -eq 'bliss-n0-compose-prototype-release-apk') {
            $row=@($global:N0FixtureCompose | Where-Object databaseId -eq $id)
            $package='app.bliss.messenger.prototype'
        } else { throw "Unexpected artifact $artifact" }
        if ($row.Count -ne 1) { throw "Unexpected run $id" }
        $global:N0FixtureDownloads += $id
        $apk=Join-Path $dest 'app-release-unsigned.apk'
        [IO.File]::WriteAllBytes($apk,[byte[]](1,2,3,4))
        $hash=(Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
        if ($global:N0FixtureCorrupt) { $hash='bad' }
        @{commit=$row[0].headSha;package=$package;sha256=$hash} | ConvertTo-Json | Set-Content -Encoding UTF8 (Join-Path $dest 'n0-build.json')
        return
    }
    throw "Unexpected GH arguments: $args"
}
function Assert-Equal($Actual,$Expected,[string]$Label) {
    if ([string]$Actual -ne [string]$Expected) { throw "$Label expected $Expected, got $Actual" }
}
function Read-TestProvenance([string]$Folder) {
    $files=@(Get-ChildItem -Path $Folder -Recurse -Filter provenance.json -File)
    Assert-Equal $files.Count 1 'provenance count'
    return (Get-Content $files[0].FullName -Raw | ConvertFrom-Json)
}
function Expect-Failure([string]$Revision,[string]$Reason,[string]$Name) {
    $out=Join-Path $tmp $Name
    $caught=$false
    try { & $installer -Revision $Revision -DownloadOnly -OutputRoot $out }
    catch {
        if ($_.Exception.Message -notlike "*$Reason*") { throw }
        $caught=$true
    }
    if (-not $caught) { throw "Expected failure: $Reason" }
}
try {
    $global:N0FixtureDownloads=@()
    $global:N0FixtureCorrupt=$false
    $global:N0FixtureCap=@((New-Run 301 $shaC '2026-12-20T15:00:00Z'),(New-Run 101 $shaA '2026-12-20T14:00:00Z'),(New-Run 99 $shaB '2026-12-20T13:00:00Z'))
    $global:N0FixtureCompose=@((New-Run 201 $shaA '2026-12-20T14:00:00Z'),(New-Run 199 $shaB '2026-12-20T13:00:00Z'))
    $exact=Join-Path $tmp 'exact'
    & $installer -Revision ($shaA.Substring(0,7)) -DownloadOnly -OutputRoot $exact
    $meta=Read-TestProvenance $exact
    Assert-Equal $meta.commit $shaA 'explicit short SHA'
    Assert-Equal $meta.capacitorRun 101 'Capacitor run'
    Assert-Equal $meta.composeRun 201 'Compose run'
    Assert-Equal ($global:N0FixtureDownloads -join ',') '101,201' 'downloaded exact runs'
    $latest=Join-Path $tmp 'latest'
    & $installer -DownloadOnly -OutputRoot $latest
    Assert-Equal (Read-TestProvenance $latest).commit $shaA 'newest matching pair, not unmatched newer Capacitor'
    $global:N0FixtureCap=@((New-Run 99 $shaB '2026-12-20T13:00:00Z'))
    $global:N0FixtureCompose=@((New-Run 199 $shaB '2026-12-20T13:00:00Z'))
    $single=Join-Path $tmp 'single'
    & $installer -Revision $shaB -DownloadOnly -OutputRoot $single
    Assert-Equal (Read-TestProvenance $single).commit $shaB 'single-result JSON array'
    $global:N0FixtureCorrupt=$true
    Expect-Failure $shaB 'Build manifest mismatch' 'corrupt'
    $global:N0FixtureCorrupt=$false
    $global:N0FixtureCompose=@()
    Expect-Failure $shaB 'No successful matching APK pair' 'empty'
    $global:N0FixtureCompose=@((New-Run 200 $shaB '2026-12-20T14:00:00Z' 'failure'))
    Expect-Failure $shaB 'Compose CI 200 ended: failure' 'failed'
    Write-Host "PASS: N0 installer selection and artifact manifest regression (PowerShell $($PSVersionTable.PSVersion))"
} finally {
    Remove-Item Function:\gh -ErrorAction SilentlyContinue
    Remove-Variable N0FixtureCap,N0FixtureCompose,N0FixtureCorrupt,N0FixtureDownloads -Scope Global -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $tmp -Recurse -Force
}
