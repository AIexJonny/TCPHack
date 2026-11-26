# F:/TCPHack/tools/tests/run-crystal-trace.ps1
param([string]$JdkHome = $env:JAVA_HOME)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$mcJar = Get-ChildItem -LiteralPath (Join-Path $root '.gradle/loom-cache/minecraftMaven') -Recurse -Filter '*merged*.jar' | Select-Object -First 1 -ExpandProperty FullName
if (-not $mcJar) { throw 'Run the normal Gradle build first to prepare mapped Minecraft dependencies.' }
$outDir = Join-Path $root 'build/tmp/crystal-trace-tests'
New-Item -ItemType Directory -Force $outDir | Out-Null
$javac = if ($JdkHome) { Join-Path $JdkHome 'bin/javac.exe' } else { (Get-Command javac -ErrorAction Stop).Source }
$java = if ($JdkHome) { Join-Path $JdkHome 'bin/java.exe' } else { (Get-Command java -ErrorAction Stop).Source }
& $javac -encoding UTF-8 -cp $mcJar -d $outDir (Join-Path $root 'src/main/java/team/tcp/api/utils/combat/CrystalTrace.java') (Join-Path $PSScriptRoot 'CrystalTraceRegression.java')
if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
& $java -cp "$outDir;$mcJar" CrystalTraceRegression
if ($LASTEXITCODE -ne 0) { throw "trace regression failed: $LASTEXITCODE" }
