$ErrorActionPreference='Stop'
$tools=New-Item -Force -ItemType Directory (Join-Path $PSScriptRoot '../.local/tools')
function InstallArchive($name,$url,$hash) {
    $dir=New-Item -Force -ItemType Directory (Join-Path $tools $name)
    $path=Join-Path $dir ($url.Split('/')[-1])
    if (!(Test-Path $path) -or (Get-FileHash $path).Hash -ne $hash) {
        curl.exe -fsSL --retry 3 $url -o $path
        if ($LASTEXITCODE -or (Get-FileHash $path).Hash -ne $hash) { throw "Checksum failed for $name" }
    }
    tar -xf $path -C $dir
    if ($LASTEXITCODE) {throw "Extraction failed for $name"}
}
foreach ($pkg in @(@('prometheus','prometheus/prometheus','v3.16.0','prometheus-3.16.0.windows-amd64.zip'),
                    @('k6','grafana/k6','v2.4.0','k6-v2.4.0-windows-amd64.zip'),
                    @('jaeger','jaegertracing/jaeger','v2.23.0','jaeger-2.23.0-windows-amd64.tar.gz'))) {
    $release=Invoke-RestMethod "https://api.github.com/repos/$($pkg[1])/releases/tags/$($pkg[2])"
    $asset=$release.assets | Where-Object name -eq $pkg[3]
    if ($asset.digest -notlike 'sha256:*') {throw 'Missing SHA256'}
    InstallArchive $pkg[0] $asset.browser_download_url $asset.digest.Substring(7)
}
InstallArchive grafana 'https://dl.grafana.com/grafana/release/13.2.2/grafana_13.2.2_34846740809_windows_amd64.tar.gz' '3372d0577aa271b7d724fba7e402bc90f49653f86827900fea4a12ad67b46da5'
$url='https://repo.maven.apache.org/maven2/io/opentelemetry/javaagent/opentelemetry-javaagent/2.34.0/opentelemetry-javaagent-2.34.0.jar'
curl.exe -fsSL $url -o "$tools/opentelemetry-javaagent.jar"
if ($LASTEXITCODE -or (Get-FileHash -Algorithm SHA1 "$tools/opentelemetry-javaagent.jar").Hash -ne (Invoke-RestMethod "$url.sha1").Trim()) { throw 'Tracing agent checksum failed' }
