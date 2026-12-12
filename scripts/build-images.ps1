param([string]$Project = (Join-Path $PSScriptRoot '..'))
$ErrorActionPreference = 'Stop'
$projectPath = (Resolve-Path $Project).Path
$version = ([xml](Get-Content "$projectPath/pom.xml" -Raw)).project.version
$outputDir = New-Item -Force -ItemType Directory "$projectPath/release/v$version/images"
foreach ($module in 'bank','switch','notifier','recon') {
    $image = "clearline/${module}:$version"
    docker build -f "$projectPath/deploy/Dockerfile" --build-arg "MODULE=$module" -t $image $projectPath
    if ($LASTEXITCODE) { throw "Image assembly failed for $module" }
    docker save -o "$outputDir/$module.tar" $image
    if ($LASTEXITCODE) { throw "Image export failed for $module" }
}
