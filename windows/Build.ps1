[CmdletBinding()]
param([switch]$Zip)

$ErrorActionPreference = 'Stop'
$settings = @{
    DOTNET_CLI_TELEMETRY_OPTOUT = '1'
    DOTNET_NOLOGO = '1'
}
$storage = 'D:\Android\TagSprig'
if (Test-Path -LiteralPath $storage -PathType Container) {
    $temp = Join-Path $storage 'Temp'
    [void][System.IO.Directory]::CreateDirectory($temp)
    $settings.TEMP = $settings.TMP = $settings.TMPDIR = $temp
    $settings.DOTNET_CLI_HOME = $temp
    $settings.NUGET_PACKAGES = Join-Path $storage 'NuGet'
    $settings.NUGET_HTTP_CACHE_PATH = Join-Path $temp 'nuget-http'
}

$previous = @{}
Push-Location -LiteralPath (Split-Path -Parent $PSScriptRoot)
try {
    foreach ($key in $settings.Keys) {
        $previous[$key] = [Environment]::GetEnvironmentVariable($key)
        [Environment]::SetEnvironmentVariable($key, $settings[$key])
    }

    # Reuse the Android task's pinned revision, checksums and up-to-date checks.
    & .\gradlew.bat :app:prepareVisualModel
    if ($LASTEXITCODE -ne 0) { throw 'Could not prepare the local search model.' }

    $output = Join-Path $PSScriptRoot 'build\TagSprig-Windows'
    & dotnet publish .\windows\TagSprig.csproj -c Release -r win-x64 --self-contained true -o $output
    if ($LASTEXITCODE -ne 0) { throw 'TagSprig for Windows failed to build.' }
    foreach ($file in 'TagSprig.exe', 'Models\clip.onnx', 'Models\clip-vocab.txt') {
        if (-not (Test-Path -LiteralPath (Join-Path $output $file) -PathType Leaf)) {
            throw "Missing required output: $file"
        }
    }

    if ($Zip) {
        $archive = Join-Path $PSScriptRoot 'build\TagSprig-Windows-x64.zip'
        Compress-Archive -LiteralPath $output -DestinationPath $archive -Force
        Write-Host "Created $archive"
    }
}
finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key])
    }
    Pop-Location
}
