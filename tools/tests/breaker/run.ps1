# F:/TCPHack/tools/tests/breaker/run.ps1
param([string]$JavaHome = 'D:\Java\zulu21')
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '../../..')).Path
$out = Join-Path ([System.IO.Path]::GetTempPath()) ('breaker-stub-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $out | Out-Null
try {
  $stubs = @(Get-ChildItem (Join-Path $PSScriptRoot 'stubs') -Filter '*.java' -Recurse | ForEach-Object FullName)
  $sources = $stubs + @((Join-Path $PSScriptRoot 'BreakerCallsiteRegression.java'), (Join-Path $root 'src/main/java/team/tcp/mod/modules/impl/combat/Breaker.java'), (Join-Path $root 'src/main/java/team/tcp/api/utils/combat/MiningFootprint.java'))
  & (Join-Path $JavaHome 'bin/javac.exe') --release 21 -encoding UTF-8 -d $out @sources
  if ($LASTEXITCODE -ne 0) { throw "javac failed: $LASTEXITCODE" }
  & (Join-Path $JavaHome 'bin/java.exe') -cp $out BreakerCallsiteRegression
  if ($LASTEXITCODE -ne 0) { throw "regression failed: $LASTEXITCODE" }
} finally {
  Remove-Item -LiteralPath $out -Recurse -Force
}
