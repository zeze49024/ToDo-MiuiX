# Read the MiSans license at https://hyperos.mi.com/font/zh/download/ before use.
param([string]$Archive)
$ErrorActionPreference = 'Stop'
$target = Join-Path $PSScriptRoot 'app/src/main/res/font/misans_vf.ttf'
$sha = '0DDEF90648998900175CFDCA9A6F087A2544C182F130B0AD4F7E94A03A115E79'
if ((Test-Path $target) -and (Get-FileHash $target).Hash -eq $sha) { return }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$download = !$Archive
$temp = [IO.Path]::GetTempFileName()
try {
    if ($download) {
        $Archive = [IO.Path]::GetTempFileName()
        Invoke-WebRequest -UseBasicParsing 'https://hyperos.mi.com/font-download/MiSans.zip' -OutFile $Archive
    }
    $zip = [IO.Compression.ZipFile]::OpenRead((Resolve-Path $Archive).Path)
    try {
        $font = $zip.Entries | Where-Object { $_.Name -eq 'MiSansVF.ttf' } | Select-Object -First 1
        [IO.Compression.ZipFileExtensions]::ExtractToFile($font, $temp, $true)
    } finally { $zip.Dispose() }
    if ((Get-FileHash $temp).Hash -ne $sha) { throw 'Unexpected MiSans VF checksum. Check the upstream version.' }
    [void][IO.Directory]::CreateDirectory((Split-Path $target))
    Copy-Item -LiteralPath $temp -Destination $target
} finally {
    Remove-Item -LiteralPath $temp
    if ($download -and $Archive) { Remove-Item -LiteralPath $Archive }
}
