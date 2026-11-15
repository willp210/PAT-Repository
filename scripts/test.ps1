param(
    [string]$KotlinHome = "$env:ProgramFiles\Android\Android Studio\plugins\Kotlin\kotlinc",
    [string]$JavaHome = "$env:ProgramFiles\Android\Android Studio\jbr"
)
$ErrorActionPreference = 'Stop'
$workspace = Split-Path -Parent $PSScriptRoot
$java = Join-Path $JavaHome 'bin\java.exe'
$compiler = Join-Path $KotlinHome 'lib\kotlin-compiler.jar'
if (!(Test-Path -LiteralPath $java) -or !(Test-Path -LiteralPath $compiler)) {
    throw 'Provide -KotlinHome and -JavaHome pointing to an existing Kotlin compiler and JDK. No downloads are performed.'
}
$outputDirectory = Join-Path $workspace 'build'
New-Item -ItemType Directory -Path $outputDirectory -Force | Out-Null
$jar = Join-Path $outputDirectory 'pat-core-tests.jar'
$sources = @(Get-ChildItem -LiteralPath (Join-Path $workspace 'src') -Recurse -Filter '*.kt' | Sort-Object FullName | ForEach-Object { $_.FullName })
& $java '-Dkotlin.daemon.enabled=false' '-cp' (Join-Path $KotlinHome 'lib\*') 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler' '-kotlin-home' $KotlinHome '-jvm-target' '17' '-Werror' '-include-runtime' '-d' $jar @sources
if ($LASTEXITCODE -ne 0) { throw "Kotlin compilation failed ($LASTEXITCODE)." }
& $java '-cp' $jar 'pat.core.CoreTestsKt'
if ($LASTEXITCODE -ne 0) { throw "Core tests failed ($LASTEXITCODE)." }
