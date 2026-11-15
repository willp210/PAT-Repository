param(
    [string]$KotlinHome = "$env:ProgramFiles\Android\Android Studio\plugins\Kotlin\kotlinc",
    [string]$JavaHome = "$env:ProgramFiles\Android\Android Studio\jbr"
)
$ErrorActionPreference = 'Stop'
$workspace = Split-Path -Parent $PSScriptRoot
$java = Join-Path $JavaHome 'bin\java.exe'
$dependencyDirectory = Join-Path $workspace '.local-deps'
$jars = @()
foreach ($line in Get-Content -LiteralPath (Join-Path $workspace 'storage-contract\dependencies.sha256')) {
    if ($line -notmatch '^([0-9a-f]{64})  ([a-z0-9.-]+\.jar)$') { throw 'Invalid dependency manifest entry.' }
    $expectedHash = $Matches[1]
    $dependencyPath = Join-Path $dependencyDirectory $Matches[2]
    if (!(Test-Path -LiteralPath $dependencyPath)) { throw "Missing offline dependency: $dependencyPath. See storage-contract/README.md; no downloads are performed." }
    if ((Get-FileHash -LiteralPath $dependencyPath -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expectedHash) { throw "Dependency hash mismatch: $dependencyPath" }
    $jars += $dependencyPath
}
$outputDirectory = Join-Path $workspace 'build'
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$jar = Join-Path $outputDirectory 'pat-sqlite-journal-tests.jar'
$sources = @(
    Get-ChildItem -LiteralPath (Join-Path $workspace 'src\main') -Recurse -Filter '*.kt'
    Get-ChildItem -LiteralPath (Join-Path $workspace 'storage-contract\src\main') -Recurse -Filter '*.kt'
    Get-ChildItem -LiteralPath (Join-Path $workspace 'sqlite-journal\src') -Recurse -Filter '*.kt'
) | Sort-Object FullName | ForEach-Object { $_.FullName }
$dependencies = $jars -join [IO.Path]::PathSeparator
& $java '-Dkotlin.daemon.enabled=false' '-cp' (Join-Path $KotlinHome 'lib\*') 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler' '-kotlin-home' $KotlinHome '-jvm-target' '17' '-Werror' '-classpath' $dependencies '-include-runtime' '-d' $jar @sources
if ($LASTEXITCODE -ne 0) { throw "SQLite journal compilation failed ($LASTEXITCODE)." }
$runtime = (@($jar) + $jars) -join [IO.Path]::PathSeparator
& $java '-cp' $runtime 'pat.storage.SQLiteJournalTestsKt' (Join-Path $workspace 'storage-contract\golden')
if ($LASTEXITCODE -ne 0) { throw "SQLite journal tests failed ($LASTEXITCODE)." }
