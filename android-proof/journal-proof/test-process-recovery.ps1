param(
    [string]$Adb = 'C:\Users\USER\AppData\Local\Android\Sdk\platform-tools\adb.exe'
)
$ErrorActionPreference = 'Stop'
# Only this authorized AVD and this proof package. No device discovery or broad process killing.
$serial = 'emulator-5554'
$package = 'pat.journalproof'
$component = 'pat.journalproof/pat.storage.JournalProofRunner'
$avd = & $Adb -s $serial emu avd name
if ($LASTEXITCODE -ne 0 -or $avd[0].Trim() -ne 'Medium_Phone_API_37.0') { throw 'Unexpected emulator' }
$output = Join-Path $PSScriptRoot ('build\recovery-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $output | Out-Null
Write-Output "Retained host evidence: $output"
foreach ($point in @('AFTER_INSERT', 'AFTER_HEAD', 'AFTER_COMMIT')) {
    $run = 'recovery-' + $point + '-' + [Guid]::NewGuid().ToString('N')
    $stdout = Join-Path $output "$point-writer.txt"
    $stderr = Join-Path $output "$point-writer-stderr.txt"
    $child = Start-Process -FilePath $Adb -ArgumentList @('-s',$serial,'shell','am','instrument','-w',
        '-e','phase','writer','-e','point',$point,'-e','run',$run,$component) -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    $deadline = [DateTime]::UtcNow.AddSeconds(60)
    $ready = ''
    do {
        # Windows PowerShell treats expected native stderr as an error under Stop.
        # A missing marker while the writer starts is an expected polling condition.
        $ErrorActionPreference = 'Continue'
        try { $marker = & $Adb -s $serial shell run-as $package cat "files/$run/ready.txt" 2>$null }
        finally { $ErrorActionPreference = 'Stop' }
        if ($LASTEXITCODE -eq 0) { $ready = ($marker -join '').Trim() }
        if ($ready) { break }
        if ($child.HasExited) { throw "Writer exited before $point; see $stdout" }
        Start-Sleep -Milliseconds 200
    } while ([DateTime]::UtcNow -lt $deadline)
    if ($ready -notmatch "^READY:${point}:pid=([0-9]+)$") { throw "Missing/invalid readiness marker: $ready" }
    $writerPid = $Matches[1]
    $activePid = (& $Adb -s $serial shell pidof $package) -join ''
    if ($LASTEXITCODE -ne 0 -or $activePid.Trim() -ne $writerPid -or $child.HasExited) { throw 'Writer is not live at marked boundary' }
    Write-Output "$point confirmed live PID $writerPid at boundary; run=$run"
    & $Adb -s $serial shell am force-stop $package
    if ($LASTEXITCODE -ne 0) { throw 'Proof package force-stop failed' }
    if (!$child.WaitForExit(10000)) { throw 'Writer instrumentation did not terminate' }
    $stillAlive = (& $Adb -s $serial shell pidof $package) -join ''
    if ($stillAlive.Trim()) { throw 'Writer process remains alive' }
    $verification = & $Adb -s $serial shell am instrument -w -e phase verify -e point $point -e run $run $component
    $exitCode = $LASTEXITCODE
    $verification | Set-Content -LiteralPath (Join-Path $output "$point-verification.txt")
    $verification | Write-Output
    if ($exitCode -ne 0 -or ($verification -join "`n") -notmatch 'JOURNAL PROOF PASS: verify' -or
        ($verification -join "`n") -match 'JOURNAL PROOF FAIL') { throw "Recovery failed at $point" }
    $verificationText = $verification -join "`n"
    if ($verificationText -notmatch 'pid=([0-9]+);') { throw 'Missing new-process PID' }
    if ($Matches[1] -eq $writerPid) { throw 'Verification did not use a different PID' }
}
Write-Output 'Android process recovery: 3 passed, 0 failed.'
