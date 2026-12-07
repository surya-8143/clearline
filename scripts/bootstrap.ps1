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
$jdk = (Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/25/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse')[0].binary.package
Install-Archive jdk $jdk.link SHA256 $jdk.checksum
$url = 'https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.11/apache-maven-3.9.11-bin.zip'
Install-Archive maven $url SHA512 ((Invoke-RestMethod "$url.sha512").Trim())
