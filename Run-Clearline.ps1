param([ValidateSet('demo','serve','check','qualify','observe','observe-check','benchmark','access')][string]$Mode='demo')
$ErrorActionPreference = 'Stop'
$toolsDir = Join-Path $PSScriptRoot '.local/tools'
$python = (Get-Command python -CommandType Application -ErrorAction Stop | Select-Object -First 1).Source
& $python -c "import sys; sys.exit(0 if sys.version_info >= (3,11,4) else 1)"
if ($LASTEXITCODE) { throw 'Clearline requires Python 3.11.4 or newer.' }
if (!(Get-ChildItem "$toolsDir/*/bin/javac.exe" -ErrorAction SilentlyContinue)) {
    $archive = Join-Path $toolsDir 'jdk.zip'
    if (!(Test-Path $archive)) { throw 'Use Start-Clearline.ps1 for a source build, or extract the Windows release archive.' }
    $expected = (Get-Content "$toolsDir/jdk.sha256" -Raw).Trim()
    if ((Get-FileHash $archive -Algorithm SHA256).Hash -ne $expected) { throw 'Bundled JDK checksum mismatch.' }
    & tar.exe -xf $archive -C $toolsDir
    if ($LASTEXITCODE) { throw 'Bundled JDK extraction failed.' }
}
& $python "$PSScriptRoot/scripts/local.py" $Mode
exit $LASTEXITCODE
