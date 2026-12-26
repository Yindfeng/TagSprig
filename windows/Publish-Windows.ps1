# Run with a licensed, non-preview x64 Visual C++ redist directory and the .NET 10 SDK.
# Example at the repository root, using a fresh staging directory on D:
# .\windows\Publish-Windows.ps1 -Crt $env:VCToolsRedistDir\x64\Microsoft.VC143.CRT -Destination D:\...\release
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Crt,
    [Parameter(Mandatory)][string]$Destination,
    [string]$RepoRoot = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = 'Stop'
$crtDir = (Get-Item -LiteralPath $Crt).FullName
$project = Join-Path $RepoRoot 'windows\TagSprig.csproj'
$targets = Join-Path $PSScriptRoot 'portable.targets'
$version = ([xml](Get-Content -LiteralPath $project -Raw)).Project.PropertyGroup.Version
if ($version -notmatch '^\d+\.\d+(\.\d+)?$') { throw 'Missing release version.' }
$runtime = 'msvcp140.dll','msvcp140_1.dll','vcruntime140.dll','vcruntime140_1.dll'
if ($crtDir -notmatch '\\VC\\Redist\\MSVC\\[^\\]+\\x64\\Microsoft\.VC\d+\.CRT$') {
    throw 'Supply the unmodified x64 Microsoft.VC*.CRT folder from the Visual Studio VC Redist tree.'
}
foreach ($name in $runtime) {
    $dll = Get-Item -LiteralPath (Join-Path $crtDir $name)
    $sig = Get-AuthenticodeSignature -LiteralPath $dll.FullName
    if ($dll.VersionInfo.IsPreRelease -or $dll.VersionInfo.IsDebug -or
        $sig.Status -ne 'Valid' -or $sig.SignerCertificate.Subject -notmatch '\bO=Microsoft Corporation,') {
        throw "Expected a Microsoft-signed release CRT: $name"
    }
}

$dest = [IO.Path]::GetFullPath($Destination)
$folder = Join-Path $dest 'tagsprig'
$zip = Join-Path $dest "tagsprig-Windows-v$version-x64.zip"
$manifest = Join-Path $dest 'bundle-contents.txt'
foreach ($item in $folder,$zip,$manifest) {
    if (Test-Path -LiteralPath $item) { throw "Use a new destination to avoid overwriting: $item" }
}
[void][IO.Directory]::CreateDirectory($dest)
$arguments = @(
    'publish', $project, '-c', 'Release', '-r', 'win-x64', '--self-contained', 'true',
    '-p:PublishSingleFile=true', '-p:IncludeNativeLibrariesForSelfExtract=true',
    '-p:DebugSymbols=false', '-p:DebugType=None',
    "-p:CustomAfterMicrosoftCommonTargets=$targets", "-p:WindowsAppLocalCRT=$crtDir",
    "-p:ReleaseManifest=$manifest", '-o', $folder
)
& dotnet @arguments
if ($LASTEXITCODE -ne 0) { throw 'Windows publish failed.' }
$bundle = Get-Content -LiteralPath $manifest -Encoding UTF8
foreach ($name in ($runtime + @('TagSprig.dll','System.Private.CoreLib.dll','PresentationFramework.dll',
                               'onnxruntime.dll','onnxruntime_providers_shared.dll'))) {
    if ($name -notin $bundle) { throw "Missing runtime component: $name" }
}
$exe = Get-Item -LiteralPath (Join-Path $folder 'TagSprig.exe')
if ($exe.VersionInfo.ProductVersion.Split('+')[0] -ne $version) { throw 'Version mismatch.' }
$notices = Join-Path $folder 'Notices'
$lines = @(
    'Microsoft Visual C++ Runtime for Windows x64',
    $dll.VersionInfo.LegalCopyright,
    "Version $($dll.VersionInfo.ProductVersion)",
    'Unmodified redistributable files provided with this application.',
    'https://learn.microsoft.com/en-us/visualstudio/releases/2026/redistribution'
) + $runtime
[IO.File]::WriteAllLines((Join-Path $notices 'VC-Runtime.txt'), [string[]]$lines)
foreach ($notice in 'LICENSE','THIRD_PARTY.md','Apache-2.0.txt','MobileNet.txt',
         'ONNX-Runtime-LICENSE.txt','ONNX-Runtime-ThirdPartyNotices.txt','Chinese-CLIP-LICENSE.txt',
         'Microsoft.NETCore.App.Runtime.win-x64\LICENSE.TXT',
         'Microsoft.NETCore.App.Runtime.win-x64\THIRD-PARTY-NOTICES.TXT',
         'Microsoft.WindowsDesktop.App.Runtime.win-x64\LICENSE') {
    if (!(Test-Path -LiteralPath (Join-Path $notices $notice) -PathType Leaf)) { throw "Missing notice: $notice" }
}
$model = 'Models\mobilenetv2-7.onnx'
if ((Get-FileHash -LiteralPath (Join-Path $folder $model)).Hash -ne
    (Get-FileHash -LiteralPath (Join-Path $RepoRoot "windows\$model")).Hash) { throw 'Wrong MobileNet model.' }
$files = Get-ChildItem -LiteralPath $folder -Recurse -Force
if (($files | Where-Object LinkType)) { throw 'Links are disallowed in a release.' }
$paths = $files | Where-Object { !$_.PSIsContainer } | ForEach-Object { $_.FullName.Substring($folder.Length+1) }
foreach ($path in ($bundle + $paths)) {
    if ($path -match '(^|[\\/])(\.git|build|Debug|tests?|Fixtures|Samples|obj|bin)([\\/]|$)|\.(pdb|lib|cs|csproj|apk|aab|java|gradle|webp|jpg|jpeg|png|keystore|pfx|sqlite|zip)$|(^|[\\/])(vocab\.txt|library\.json)$' -or
        ($path -match '\.onnx$' -and $path -ne $model)) { throw "Unexpected release payload: $path" }
}
foreach ($path in $paths) {
    if ($path -notin 'TagSprig.exe',$model -and $path -notmatch '^Notices\\(.+\\)?(LICENSE|[^\\]+\.(txt|md))$') {
        throw "Unexpected file in application directory: $path"
    }
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
[IO.Compression.ZipFile]::CreateFromDirectory($folder, $zip, [IO.Compression.CompressionLevel]::Optimal, $true)
Get-Item -LiteralPath $zip | Select-Object Name, Length, @{Name="SHA256"; Expression={(Get-FileHash -LiteralPath $_.FullName).Hash.ToLowerInvariant()}}
