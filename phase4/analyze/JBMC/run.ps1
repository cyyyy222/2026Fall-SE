[CmdletBinding()]
param(
  [string]$Jbmc = $env:JBMC_EXE,
  [string]$CoreModels = $env:JBMC_CORE_MODELS,
  [string]$Javac = 'D:\javajdk17\bin\javac.exe',
  [int]$Unwind = 4
)

$ErrorActionPreference = 'Stop'

$root = $PSScriptRoot
$classes = Join-Path $root 'classes'
$raw = Join-Path $root 'raw'
New-Item -ItemType Directory -Force -Path $classes, $raw | Out-Null

function Find-Jbmc {
  if ($Jbmc -and (Test-Path $Jbmc)) { return (Resolve-Path $Jbmc).Path }
  $cmd = Get-Command jbmc -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  $candidates = @(
    'C:\Program Files\cbmc\bin\jbmc.exe',
    'C:\Program Files\cbmc\jbmc\jbmc.exe',
    (Join-Path $root 'tools\cbmc\bin\jbmc.exe'),
    (Join-Path $root 'tools\cbmc\cbmc\bin\jbmc.exe')
  )
  foreach ($candidate in $candidates) {
    if (Test-Path $candidate) { return (Resolve-Path $candidate).Path }
  }
  $found = Get-ChildItem -Path (Join-Path $root 'tools') -Recurse -Filter 'jbmc.exe' -ErrorAction SilentlyContinue |
    Select-Object -First 1
  if ($found) { return $found.FullName }
  throw '未找到 jbmc。请安装 CBMC 6.11.0，或设置 JBMC_EXE 指向 jbmc.exe。'
}

function Find-CoreModels {
  if ($CoreModels -and (Test-Path $CoreModels)) { return (Resolve-Path $CoreModels).Path }
  $jbmcDir = Split-Path $Jbmc -Parent
  $candidates = @(
    (Join-Path $jbmcDir 'core-models.jar'),
    (Join-Path $jbmcDir '..\jbmc\core-models.jar'),
    (Join-Path $jbmcDir '..\lib\core-models.jar'),
    (Join-Path $root 'tools\cbmc\jbmc\core-models.jar')
  )
  foreach ($candidate in $candidates) {
    if (Test-Path $candidate) { return (Resolve-Path $candidate).Path }
  }
  $found = Get-ChildItem -Path (Split-Path $jbmcDir -Parent) -Recurse -Filter 'core-models.jar' -ErrorAction SilentlyContinue |
    Select-Object -First 1
  if ($found) { return $found.FullName }
  throw '未找到 core-models.jar。请设置 JBMC_CORE_MODELS 指向 JBMC 自带的 core-models.jar。'
}

$Jbmc = Find-Jbmc
$CoreModels = Find-CoreModels

Write-Host "JBMC: $Jbmc"
Write-Host "core-models: $CoreModels"

$sources = @(
  (Join-Path $root 'model\formal\FormalDomainRules.java'),
  (Join-Path $root 'harness\formal\DomainRulesHarness.java')
)
& $Javac --release 8 -encoding UTF-8 -d $classes $sources
if ($LASTEXITCODE -ne 0) { throw "javac 编译失败，退出码 $LASTEXITCODE" }

$methods = @(
  'checkPayDeadline',
  'checkPromotionDeadline',
  'checkOverlapsSymmetric',
  'checkCheckinClose',
  'checkCheckinWindow',
  'checkPayDeadlineOverflow',
  'checkPromotionDeadlineOverflow',
  'checkCheckinOpenOverflow'
)

$summary = New-Object System.Collections.Generic.List[string]
foreach ($method in $methods) {
  $outputFile = Join-Path $raw "$method.txt"
  Write-Host "`n=== $method ==="
  $output = & $Jbmc 'formal.DomainRulesHarness' `
    --function "formal.DomainRulesHarness.$method" `
    --unwind $Unwind `
    --classpath "$CoreModels;$classes" `
    --trace 2>&1
  $code = $LASTEXITCODE
  $text = ($output | Out-String)
  Set-Content -Path $outputFile -Value $text -Encoding UTF8
  Write-Host $text
  if ($text -match 'VERIFICATION SUCCESSFUL') {
    $summary.Add("PASS $method")
  } elseif ($text -match 'VERIFICATION FAILED') {
    $summary.Add("FAIL $method (counterexample in $outputFile)")
  } else {
    $summary.Add("UNKNOWN $method (exit=$code, see $outputFile)")
  }
}

$summaryFile = Join-Path $raw 'summary.txt'
$summary | Set-Content -Path $summaryFile -Encoding UTF8
Write-Host "`nJBMC 汇总："
$summary | ForEach-Object { Write-Host $_ }
Write-Host "原始输出：$raw"
