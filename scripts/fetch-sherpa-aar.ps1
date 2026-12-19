# Re-download the official sherpa-onnx Android AAR into app/libs/
param(
    [string]$Version = "2.0.4",
    [string]$DestDir = "$PSScriptRoot\..\app\libs"
)

New-Item -ItemType Directory -Force -Path $DestDir | Out-Null
$outFile = Join-Path $DestDir "sherpa-onnx-$Version.aar"
$url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$Version/sherpa-onnx-$Version.aar"

Write-Host "Downloading $url -> $outFile"
curl.exe -fL $url -o $outFile
if ($LASTEXITCODE -ne 0) {
    throw "Failed to download sherpa-onnx AAR (exit code $LASTEXITCODE)"
}
Write-Host "Done: $((Get-Item $outFile).Length) bytes"
