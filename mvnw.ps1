$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$local = Join-Path $root '.local'
$temp = Join-Path $local 'tmp'
New-Item -ItemType Directory -Force $temp | Out-Null
$env:TEMP = $temp
$env:TMP = $temp
$java = Get-ChildItem "$local/tools/*/bin/javac.exe" | Sort-Object FullName | Select-Object -First 1
if (!$java) { throw 'Run scripts/bootstrap.ps1 first.' }
$env:JAVA_HOME = $java.Directory.Parent.FullName
$maven = (Get-ChildItem "$local/tools/apache-maven-*" -Directory | Select-Object -First 1).FullName
if (!$env:JAVA_HOME -or !$maven) { throw 'Run scripts/bootstrap.ps1 first.' }
$env:MAVEN_OPTS = "-Djava.io.tmpdir=`"$temp`" -Duser.home=`"$local`" -XX:-UsePerfData"
Push-Location $root
try {
    & "$maven/bin/mvn.cmd" "-Dmaven.repo.local=$local/m2" @args
    exit $LASTEXITCODE
} finally { Pop-Location }
