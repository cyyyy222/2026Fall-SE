[CmdletBinding()]
param(
  [string]$Msi,
  [string]$Target,
  [string]$Url = 'https://github.com/diffblue/cbmc/releases/download/cbmc-6.11.0/cbmc-6.11.0-win64.msi'
)

$ErrorActionPreference = 'Stop'

if (-not $Msi) { $Msi = Join-Path $PSScriptRoot 'cbmc-6.11.0-win64.msi' }
if (-not $Target) { $Target = Join-Path $PSScriptRoot 'tools\cbmc' }

$expectedSha256 = '8dcb29c2e91329898ecde5b79198dad2f4b5ebc5cb6b7d15e892c4fe26c6ea53'

if (-not (Test-Path $Msi)) {
  Write-Host "下载 CBMC MSI：$Url"
  & curl.exe -L --retry 3 --retry-delay 2 -o $Msi $Url
  if ($LASTEXITCODE -ne 0) { throw "下载失败，退出码 $LASTEXITCODE" }
}

$hash = (Get-FileHash -Path $Msi -Algorithm SHA256).Hash.ToLowerInvariant()
if ($hash -ne $expectedSha256) {
  throw "MSI SHA256 不匹配：$hash"
}

New-Item -ItemType Directory -Force -Path $Target | Out-Null

Write-Host "解压 MSI 到：$Target"
$process = Start-Process -FilePath 'msiexec.exe' -ArgumentList @(
  '/a', "`"$Msi`"", '/qn', "TARGETDIR=`"$Target`""
) -Wait -PassThru
if ($process.ExitCode -ne 0) {
  throw "msiexec 解压失败，退出码 $($process.ExitCode)"
}

$jbmc = Get-ChildItem -Path $Target -Recurse -Filter 'jbmc.exe' -ErrorAction SilentlyContinue |
  Select-Object -First 1
if (-not $jbmc) {
  throw "解压完成，但未找到 jbmc.exe。请检查 CBMC 发行包内容。"
}

Write-Host "JBMC：$($jbmc.FullName)"
$core = Get-ChildItem -Path $Target -Recurse -Filter 'core-models.jar' -ErrorAction SilentlyContinue |
  Select-Object -First 1
if ($core) {
  Write-Host "core-models：$($core.FullName)"
} else {
  Write-Warning '未找到 core-models.jar，运行 run.ps1 时需要手动指定 -CoreModels。'
}
