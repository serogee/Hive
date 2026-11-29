# Builds the server image with Cloud Build and deploys it to Cloud Run.
# Usage: .\run server deploy [--project <id>] [--region <region>] [--service <name>] [--repository <name>] [--min-instances <n>]
# Defaults: the gcloud project, region asia-southeast1, service hive-server, repository hive, 1 minimum instance.
# It is for a first-time setup. Each run replaces the settings of the service with the settings below.
# The secrets SUPABASE_URL, DATABASE_URL, and SUPABASE_SECRET_KEY must be in Secret Manager. This script never reads their values.
. (Join-Path $PSScriptRoot 'common.ps1')

$Secrets = 'SUPABASE_URL', 'DATABASE_URL', 'SUPABASE_SECRET_KEY'
$Usage = '.\run server deploy [--project <id>] [--region <region>] [--service <name>] [--repository <name>] [--min-instances <n>]'

$settings = @{ project = ''; region = 'asia-southeast1'; service = 'hive-server'; repository = 'hive'; 'min-instances' = '1' }
$parseError = $null
for ($i = 0; $i -lt $args.Count; $i += 2) {
    $name = ([string]$args[$i]) -replace '^--', ''
    if (-not $settings.ContainsKey($name) -or ([string]$args[$i]) -notmatch '^--') {
        $parseError = "Unknown option $($args[$i]). Use: $Usage"
        break
    }
    if ($i + 1 -ge $args.Count) {
        $parseError = "$($args[$i]) needs a value. Use: $Usage"
        break
    }
    $settings[$name] = [string]$args[$i + 1]
}

Invoke-Script {
    if ($parseError) { throw $parseError }
    if ($settings['min-instances'] -notmatch '^[01]$') { throw '--min-instances must be 0 or 1, because the server runs as one instance.' }
    if (-not (Get-Command gcloud -ErrorAction SilentlyContinue)) { throw 'gcloud was not found. Install the Google Cloud CLI and run gcloud auth login.' }

    $project = $settings['project']
    if (-not $project) { $project = @(Read-Program 'gcloud' @('config', 'get-value', 'project')) | Select-Object -First 1 }
    if (-not $project -or $project -eq '(unset)') { throw 'No Google Cloud project is set. Use --project <id>, or run gcloud config set project <id>.' }
    $region = $settings['region']
    $service = $settings['service']
    $repository = $settings['repository']
    Write-Host "Project $project, region $region, service $service"

    Write-Step 'Checking the secrets and the image repository'
    foreach ($secret in $Secrets) {
        if (-not (Test-Program 'gcloud' @('secrets', 'describe', $secret, "--project=$project"))) {
            throw "Secret Manager has no secret $secret. Make it with: gcloud secrets create $secret --project=$project --data-file=<file with the value>"
        }
    }
    if (-not (Test-Program 'gcloud' @('artifacts', 'repositories', 'describe', $repository, "--location=$region", "--project=$project"))) {
        throw "Artifact Registry has no repository $repository in $region. Make it with: gcloud artifacts repositories create $repository --repository-format=docker --location=$region --project=$project"
    }

    # The image tag is the commit, so that each revision shows the code that it runs.
    $tag = @(Read-Program 'git' @('rev-parse', '--short', 'HEAD')) | Select-Object -First 1
    if (-not $tag) { $tag = 'local' }
    if (@(Read-Program 'git' @('status', '--porcelain')).Count -gt 0) {
        Write-Host 'The working tree has changes that are not committed. The image includes them.' -ForegroundColor Yellow
        $tag = "$tag-local-$(Get-Date -Format 'yyyyMMddHHmmss')"
    }
    $image = "$region-docker.pkg.dev/$project/$repository/${service}:$tag"

    Write-Step "Building $image"
    Invoke-Program 'gcloud' @(
        'builds', 'submit', "--project=$project", "--region=$region", '--config=cloudbuild.yaml',
        "--substitutions=_REGION=$region,_REPOSITORY=$repository,_SERVICE=$service,_TAG=$tag", '.'
    ) 'Cloud Build could not build the image.'

    Write-Step "Deploying $service"
    $secretList = ($Secrets | ForEach-Object { "${_}=${_}:latest" }) -join ','
    Invoke-Program 'gcloud' @(
        'run', 'deploy', $service, "--project=$project", "--region=$region", "--image=$image",
        '--allow-unauthenticated', '--port=8080',
        # Session events and room locks live in one process, so a second instance would split the sessions.
        # One instance stays running, so that sessions never wait for the server to start.
        '--max-instances=1', "--min-instances=$($settings['min-instances'])",
        # WebSockets end when the request timeout ends. 3600 seconds is the longest that Cloud Run allows.
        '--timeout=3600',
        # Question timers and session deadlines run between requests, so the CPU must stay on.
        '--no-cpu-throttling',
        '--set-env-vars=HIVE_MODE=production', "--set-secrets=$secretList",
        # The server is ready when /v1/health answers. The JVM and the database migrations take a few seconds.
        '--startup-probe=httpGet.path=/v1/health,httpGet.port=8080,periodSeconds=5,timeoutSeconds=3,failureThreshold=24'
    ) 'Cloud Run could not deploy the server.'

    $url = @(Read-Program 'gcloud' @('run', 'services', 'describe', $service, "--project=$project", "--region=$region", '--format=value(status.url)')) | Select-Object -First 1
    Write-Step 'Done'
    if ($url) {
        Write-Host "The server is at $url"
        Write-Host "Before you build a release, set hive.serverUrl=$url in $(Get-UserGradleProperties)."
    }
}
