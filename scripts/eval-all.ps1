# Runs the evaluation: the accuracy tests, then the network tests against a phone host and Cloud Run.
# Usage: .\run eval all --url <phone address> [--note "<conditions>"] [--drop firewall|software] [--no-cloud]
# The firewall drop is the default and needs PowerShell opened as administrator.
# The report goes to evaluation-reports\<date>-<commit>, which Git ignores.
. (Join-Path $PSScriptRoot 'common.ps1')

$RuleName = 'Hive evaluation reconnect drop'
$Options = @($args)

function Test-Administrator {
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent()
    return ([Security.Principal.WindowsPrincipal]$identity).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
}

# Removes the firewall rule of the reconnect test, also one that an earlier run left behind.
function Remove-DropRule {
    if (Test-Administrator) { Test-Program 'netsh' @('advfirewall', 'firewall', 'delete', 'rule', "name=$RuleName") | Out-Null }
}

Invoke-Script {
    $software = $false
    for ($i = 0; $i -lt $Options.Count; $i++) {
        if ($Options[$i] -eq '--drop' -and $i + 1 -lt $Options.Count -and $Options[$i + 1] -eq 'software') { $software = $true }
    }
    if (-not $software -and -not (Test-Administrator)) {
        throw 'The reconnect test adds a Windows Firewall rule, which needs administrator rights. Open PowerShell as administrator, or add --drop software.'
    }

    try {
        Remove-DropRule

        Write-Step 'Running the accuracy tests: import, scoring, and answer recording'
        # The tests write their rows for the report. A failed test still writes them, so the run goes on.
        try {
            Invoke-Gradle @(':evaluation:test', '--rerun', '--continue')
        } catch {
            Write-Host 'Some accuracy tests failed. The report shows which.' -ForegroundColor Yellow
        }

        Write-Step 'Building the benchmark'
        Invoke-Gradle @(':evaluation:installDist')

        Write-Step 'Running the network tests'
        $benchmark = Join-Path $Root 'evaluation\build\install\hive-evaluation\bin\hive-evaluation.bat'
        $ErrorActionPreference = 'Continue'
        & $benchmark --repo $Root @Options
        $code = $LASTEXITCODE
        $ErrorActionPreference = 'Stop'
        if ($code -eq 2) { throw 'The evaluation stopped before the network tests. See the reason above.' }
        if ($code -eq 1) { Write-Host 'Some results are FAIL. The report says which.' -ForegroundColor Yellow }
    } finally {
        Remove-DropRule
    }
}
