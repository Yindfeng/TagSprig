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
    if ($env:TEMP -and $env:TEMP.StartsWith($temp + '\', [StringComparison]::OrdinalIgnoreCase)) {
        $temp = $env:TEMP
    }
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

    $build = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot 'build'))
    $live = Join-Path $build 'TagSprig-Windows'
    $stage = Join-Path $build ('publish-' + [Guid]::NewGuid().ToString('N'))
    $output = Join-Path $stage 'TagSprig-Windows'
    & dotnet publish .\windows\TagSprig.csproj -c Release -r win-x64 --self-contained true -o $output
    if ($LASTEXITCODE -ne 0) { throw 'TagSprig for Windows failed to build.' }
    foreach ($file in 'TagSprig.exe', 'Notices\LICENSE', 'Notices\Apache-2.0.txt',
            'Notices\THIRD_PARTY.md', 'onnxruntime.dll',
            'Notices\ONNX-Runtime-LICENSE.txt', 'Notices\ONNX-Runtime-ThirdPartyNotices.txt') {
        if (-not (Test-Path -LiteralPath (Join-Path $output $file) -PathType Leaf)) {
            throw "Missing required output: $file"
        }
    }

    if ((Test-Path -LiteralPath (Join-Path $output 'Samples')) -or
            (Get-ChildItem -LiteralPath $output -Recurse -File | Where-Object {
                $_.Extension -in '.jpg','.jpeg' -or $_.Name -in 'clip.onnx','model_quantized.onnx','vocab.txt'
            })) { throw 'Unexpected photo or optional model in the portable build.' }
    if ($Zip) {
        $archive = Join-Path $PSScriptRoot 'build\TagSprig-Windows-x64.zip'
        Compress-Archive -LiteralPath $output -DestinationPath $archive -Force
        Write-Host "Created $archive"
    }
    if (!(Test-Path -LiteralPath $live)) {
        Move-Item -LiteralPath $output -Destination $live
    } else {
        # Never delete unknown files from an existing launcher directory.
        Get-ChildItem -LiteralPath $output | Copy-Item -Destination $live -Recurse -Force
    }
}
finally {
    foreach ($key in $previous.Keys) {
        [Environment]::SetEnvironmentVariable($key, $previous[$key])
    }
    Pop-Location
    if ($stage -and (Test-Path -LiteralPath $stage)) {
        $item = Get-Item -LiteralPath $stage
        if ($item.Parent.FullName -eq $build -and $item.Name -match '^publish-[a-f0-9]{32}$' -and
            !$item.LinkType -and !(Get-ChildItem -LiteralPath $stage -Force -Recurse | Where-Object LinkType)) {
            Remove-Item -LiteralPath $item.FullName -Recurse
        }
    }
}
