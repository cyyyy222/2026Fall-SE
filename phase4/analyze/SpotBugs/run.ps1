[CmdletBinding()]
param(
  [string]$JavaHome = 'D:\javajdk17',
  [string]$Maven = 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd'
)

$ErrorActionPreference = 'Stop'

$repo = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$backend = Join-Path $repo 'phase3\code\backend'
$raw = Join-Path $PSScriptRoot 'raw'

New-Item -ItemType Directory -Force -Path $raw | Out-Null
$env:JAVA_HOME = $JavaHome

Push-Location $backend
try {
  & $Maven -B -Panalysis "-Dmaven.test.skip=true" compile spotbugs:spotbugs
  if ($LASTEXITCODE -ne 0) {
    throw "SpotBugs/Maven 执行失败，退出码 $LASTEXITCODE"
  }

  $reportDir = Join-Path $backend 'target\spotbugs'
  if (-not (Test-Path $reportDir)) {
    throw "未找到报告目录：$reportDir"
  }

  Copy-Item (Join-Path $reportDir '*') $raw -Recurse -Force
  Remove-Item -Recurse -Force (Join-Path $raw 'spotbugs') -ErrorAction SilentlyContinue
  Write-Host "SpotBugs 报告已复制到：$raw"
}
finally {
  Pop-Location
}
