$ErrorActionPreference = 'Stop'
$root = Resolve-Path (Join-Path $PSScriptRoot '../..')
$target = Join-Path $root '.env'
if (Test-Path -LiteralPath $target) { throw '.env existe déjà' }
function New-Secret {
    $bytes = New-Object byte[] 32
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('/', '_').Replace('+', '-')
}
$names = 'MYSQL_ROOT_PASSWORD','AUTH_DB_PASSWORD','APPOINTMENT_DB_PASSWORD','RECORD_DB_PASSWORD','NOTIFICATION_DB_PASSWORD','RABBITMQ_PASSWORD','BOOTSTRAP_ADMIN_PASSWORD'
$content = Get-Content (Join-Path $root '.env.example') -Raw
foreach ($name in $names) { $content = $content -replace "(?m)^$name=\r?$", "$name=$(New-Secret)" }
$rawKey = (New-Secret).Replace('_', '/').Replace('-', '+') + '='
$content = $content -replace '(?m)^RECORD_KEYS=\r?$', "RECORD_KEYS=local-v1:$rawKey"
[IO.File]::WriteAllText($target, $content)
Write-Output '.env créé. Consultez le fichier local pour le mot de passe administrateur.'
