[CmdletBinding()]
param(
  [string]$JavaHome = 'D:\javajdk17',
  [string]$Maven = 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd'
)

$ErrorActionPreference = 'Stop'

$repo = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$fixtures = Join-Path $repo 'phase4\analysis-fixtures'
$raw = Join-Path $PSScriptRoot 'raw-fixtures'

New-Item -ItemType Directory -Force -Path $raw | Out-Null
$env:JAVA_HOME = $JavaHome

Push-Location $fixtures
try {
  & $Maven -B -Panalysis "-Dmaven.test.skip=true" compile spotbugs:spotbugs
  if ($LASTEXITCODE -ne 0) {
    throw "植入缺陷模块 SpotBugs 执行失败，退出码 $LASTEXITCODE"
  }

  $reportDir = Join-Path $fixtures 'target\spotbugs'
  if (-not (Test-Path $reportDir)) {
    throw "未找到报告目录：$reportDir"
  }

  Copy-Item (Join-Path $reportDir '*') $raw -Recurse -Force
  Remove-Item -Recurse -Force (Join-Path $raw 'spotbugs') -ErrorAction SilentlyContinue
  Write-Host "植入缺陷报告已复制到：$raw"
}
finally {
  Pop-Location
}
