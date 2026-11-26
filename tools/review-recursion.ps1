# F:/TCPHack/tools/review-recursion.ps1
# Precise self-recursion detector over compiled classes.
# Why precise: a crude "name appears in its own body" check floods with overload
# delegation (drawRect -> drawRect(int...) etc.). Real recursion (the R-01 bug:
# drawSafely calling itself) has an IDENTICAL name AND descriptor.
# javap prints same-class calls without a package prefix, so those are the candidates.
param([string]$ClassesDir = "F:\TCPHack\build\classes\java\main")

$javap = "C:\Program Files\Microsoft\jdk-21.0.11.10-hotspot\bin\javap.exe"
$files = Get-ChildItem $ClassesDir -Recurse -File -Filter *.class
Write-Host ("scanning classes: " + $files.Count)
$found = 0
foreach ($f in $files) {
    $rel = $f.FullName.Substring($ClassesDir.Length + 1)
    if ($rel -like "*$*") { continue }
    $cls = $rel.Substring(0, $rel.Length - 6).Replace("\", ".")
    $out = & $javap -p -c -cp $ClassesDir $cls 2>&1 | Out-String
    if ($out -match "Error:") { continue }
    $curName = ""; $curDesc = ""
    foreach ($ln in ($out -split "\r?\n")) {
        if ($ln -match "^  (?:public|private|protected|static|final|abstract|synchronized|native| )*[\w\.<>\[\], ]+ ([A-Za-z_$][\w$]*)\(([^)]*)\);\s*$") {
            $curName = $Matches[1]
            $curDesc = "(" + ($Matches[2] -replace "\s", "") + ")"
            continue
        }
        if ($ln -match "// Method ([A-Za-z_$][\w$]*):(\([^)]*\)[^\s]*)$") {
            $tn = $Matches[1]
            $td = $Matches[2]
            if ($curName -ne "" -and $tn -eq $curName -and $td -eq $curDesc) {
                Write-Host ("  !! SELF-RECURSION  " + $cls + "." + $curName + $curDesc)
                $found++
            }
        }
    }
}
Write-Host ("total real self-recursion = " + $found)