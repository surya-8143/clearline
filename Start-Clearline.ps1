param([ValidateSet('demo','serve','check')][string]$Mode = 'demo')
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if (!(Get-ChildItem "$root/.local/tools/*/bin/javac.exe" -ErrorAction SilentlyContinue) -or
    !(Get-ChildItem "$root/.local/tools/apache-maven-*/bin/mvn.cmd" -ErrorAction SilentlyContinue)) {
    & "$root/scripts/bootstrap.ps1"
}
& "$root/mvnw.ps1" -B -ntp verify
if ($LASTEXITCODE) { throw 'Maven verification failed' }
& "$root/mvnw.ps1" -B -ntp -f local-infra/pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy-dependencies "-DoutputDirectory=$root/.local/infra"
if ($LASTEXITCODE) { throw 'Infrastructure dependency resolution failed' }
& python "$root/scripts/local.py" $Mode
exit $LASTEXITCODE
