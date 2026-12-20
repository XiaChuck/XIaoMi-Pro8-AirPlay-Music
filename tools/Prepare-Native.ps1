param([Parameter(Mandatory=$true)][string]$Apk)
$ErrorActionPreference='Stop'
$file=(Resolve-Path -LiteralPath $Apk).Path
$expected='838f3ceee16ed620a0711db6c1cb1f012bba5f86c6d13f3ac3791559aa294907'
if ((Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash -ne $expected) {
  throw 'SHA-256 does not match the official CastBay 1.9.0 release.'
}
Add-Type -AssemblyName System.IO.Compression.FileSystem
$target=Join-Path $PSScriptRoot '..\app\src\main\jniLibs\armeabi-v7a'
$zip=[IO.Compression.ZipFile]::OpenRead($file)
try {
  $entries=@('libcastbay_protocol.so','libc++_shared.so') | ForEach-Object {
    $entry=$zip.GetEntry("lib/armeabi-v7a/$_")
    if($null -eq $entry){throw "Missing expected entry: $_"}
    $entry
  }
  New-Item -ItemType Directory -Path $target -Force | Out-Null
  foreach($e in $entries) {
    [IO.Compression.ZipFileExtensions]::ExtractToFile($e,(Join-Path $target $e.Name),$true)
    Write-Output "Prepared $($e.Name)"
  }
} finally {$zip.Dispose()}
