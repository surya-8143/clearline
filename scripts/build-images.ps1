param([string]$Project = (Join-Path $PSScriptRoot '..'))
$ErrorActionPreference = 'Stop'
$projectPath = (Resolve-Path $Project).Path
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$outputDir = New-Item -Force -ItemType Directory "$root/release/images"
$cacheDir = New-Item -Force -ItemType Directory "$root/.local/jib"
foreach ($module in 'bank','switch','notifier','recon') {
    & "$root/mvnw.ps1" -B -ntp -f "$projectPath/$module/pom.xml" com.google.cloud.tools:jib-maven-plugin:3.5.3:buildTar `
        "-Djib.from.image=eclipse-temurin:25-jre@sha256:9d77fb5aea608a432ba5d27f56955e785b8f7f2f646672f702d1c662d4de556c" `
        "-Djib.to.image=clearline/${module}:1.0.0" "-Djib.outputPaths.tar=$outputDir/$module.tar" `
        "-Djib.container.user=65532:65532" "-Djib.baseImageCache=$cacheDir/base" "-Djib.applicationCache=$cacheDir/$module"
    if ($LASTEXITCODE) { throw "Image assembly failed for $module" }
}
