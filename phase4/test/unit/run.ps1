[CmdletBinding()]
param(
  [string]$JavaHome = 'D:\javajdk17',
  [string]$Maven = 'D:\maven\apache-maven-3.9.4\bin\mvn.cmd'
)

$ErrorActionPreference = 'Stop'

$repo = Resolve-Path (Join-Path $PSScriptRoot '..\..\..')
$backend = Join-Path $repo 'phase3\code\backend'
$env:JAVA_HOME = $JavaHome

Push-Location $backend
try {
  & $Maven -B -Pexp4-unit "-Dtest=DomainRulesBoundaryTest" test
  if ($LASTEXITCODE -ne 0) {
    throw "Unit tests failed with exit code $LASTEXITCODE"
  }
  Write-Host "JaCoCo report: $backend\target\site\jacoco\index.html"
}
finally {
  Pop-Location
}
