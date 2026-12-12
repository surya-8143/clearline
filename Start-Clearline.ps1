param([ValidateSet('demo','serve','check','qualify','observe','observe-check','benchmark','access')][string]$Mode = 'demo')
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
if (!(Get-ChildItem "$root/.local/tools/*/bin/javac.exe" -ErrorAction SilentlyContinue) -or
    !(Get-ChildItem "$root/.local/tools/apache-maven-*/bin/mvn.cmd" -ErrorAction SilentlyContinue)) {
    & "$root/scripts/bootstrap.ps1"
}
& "$root/mvnw.ps1" -B -ntp verify
if ($LASTEXITCODE) { throw 'Maven verification failed' }
& "$root/mvnw.ps1" -B -ntp -f local-infra/pom.xml org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy-dependencies "-DoutputDirectory=$root/.local/infra-1.0.1"
if ($LASTEXITCODE) { throw 'Infrastructure dependency resolution failed' }
if ($env:CLEARLINE_COVERAGE -eq '1') {
    & "$root/mvnw.ps1" -B -ntp -N org.apache.maven.plugins:maven-dependency-plugin:3.11.0:copy "-Dartifact=org.jacoco:org.jacoco.cli:0.8.16:jar:nodeps" "-DoutputDirectory=$root/.local/tools"
    if ($LASTEXITCODE) { throw 'Coverage reporting dependency resolution failed' }
}
& python "$root/scripts/local.py" $Mode
exit $LASTEXITCODE
