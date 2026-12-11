$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$tools = New-Item -ItemType Directory -Force (Join-Path $PSScriptRoot '../.local/tools')
function Install-Archive($name, $url, $algorithm, $digest) {
    $archive = Join-Path $tools "$name.zip"
    if (!(Test-Path $archive) -or (Get-FileHash $archive -Algorithm $algorithm).Hash -ne $digest) {
        curl.exe --fail --location --retry 3 --output "$archive.part" $url
        if ($LASTEXITCODE -ne 0) { throw "Download failed for $name" }
        if ((Get-FileHash "$archive.part" -Algorithm $algorithm).Hash -ne $digest) { throw "Checksum mismatch for $name" }
        Move-Item -Force "$archive.part" $archive
    }
    tar -xf $archive -C $tools
    if ($LASTEXITCODE -ne 0) { throw "Cannot extract $archive" }
}
$jdkUrl = 'https://github.com/adoptium/temurin25-binaries/releases/download/jdk-25.0.5.1%2B2/OpenJDK25U-jdk_x64_windows_hotspot_25.0.5.1_2.zip'
Install-Archive jdk $jdkUrl SHA256 '849d380ab0a64d9098e7d3a2de28beb73841c3b255c8284f019ccd8748c5eb5b'
$url = 'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.zip'
Install-Archive maven $url SHA512 ((Invoke-RestMethod "$url.sha512").Trim())
