<#
.SYNOPSIS
  Sprint 5: frontend'i yerel agda HTTPS ile acar; sofor telefonundan gercek GPS denemesi icin.

.DESCRIPTION
  Telefon tarayicisi konumu yalniz guvenli baglantida (HTTPS) verir. Bu betik:
    1. mkcert'i bulur (PATH'te ya da Next.js'in indirdigi kopya).
    2. localhost + 127.0.0.1 + bu bilgisayarin yerel ag IP'si icin sertifika uretir (frontend\certificates\).
    3. next dev'i HTTPS ile tum arayuzlerde (0.0.0.0) dinletir; DEV_ALLOWED_ORIGINS'e IP'yi yazar.
  Backend (8080) ayrica calisiyor olmali (scripts\start-backend.ps1); telefon backend'e degil, yalniz
  frontend'e (BFF) baglanir.

  Bir kerelik hazirlik ve telefona kok sertifika kurulumu: docs\design\TELEFON_GPS_TEST.md

.PARAMETER Ip
  Telefonun erisecegi yerel ag IP'si. Verilmezse varsayilan agdaki IPv4 adresi secilir.

.PARAMETER Port
  HTTPS portu. Varsayilan 3443 (gunluk http 3000 ile cakismaz).

.EXAMPLE
  powershell -ExecutionPolicy Bypass -File scripts\dev-https.ps1
  powershell -ExecutionPolicy Bypass -File scripts\dev-https.ps1 -Ip 192.168.1.20
#>
param(
  [string]$Ip,
  [int]$Port = 3443
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$frontend = Join-Path $root "frontend"

# 1) mkcert
$found = Get-Command mkcert -ErrorAction SilentlyContinue
$mkcert = if ($found) { $found.Source } else { $null }
if (-not $mkcert) {
  $cached = Join-Path $env:LOCALAPPDATA "mkcert\mkcert-v1.4.4-windows-amd64.exe"
  if (Test-Path $cached) { $mkcert = $cached }
}
if (-not $mkcert) {
  Write-Host "mkcert bulunamadi. Kurulum icin: winget install FiloSottile.mkcert" -ForegroundColor Yellow
  Write-Host "Ayrinti: docs\design\TELEFON_GPS_TEST.md" -ForegroundColor Yellow
  exit 1
}
$caRoot = (& $mkcert -CAROOT).Trim()
if (-not (Test-Path (Join-Path $caRoot "rootCA.pem"))) {
  Write-Host "mkcert kok sertifikasi yok. Bir kez su komutu calistirin (Windows guven deposuna ekler):" -ForegroundColor Yellow
  Write-Host "  & `"$mkcert`" -install" -ForegroundColor Yellow
  exit 1
}

# 2) IP
if (-not $Ip) {
  $route = Get-NetRoute -DestinationPrefix "0.0.0.0/0" -ErrorAction SilentlyContinue |
    Sort-Object RouteMetric, InterfaceMetric | Select-Object -First 1
  if ($route) {
    $Ip = (Get-NetIPAddress -InterfaceIndex $route.InterfaceIndex -AddressFamily IPv4 -ErrorAction SilentlyContinue |
      Select-Object -First 1).IPAddress
  }
}
if (-not $Ip) { Write-Host "Yerel ag IP'si bulunamadi; -Ip ile verin." -ForegroundColor Red; exit 1 }

# 3) Sertifika (IP degisince yeniden uretilir)
$certDir = Join-Path $frontend "certificates"
New-Item -ItemType Directory -Force $certDir | Out-Null
$cert = Join-Path $certDir "lan.pem"
$key = Join-Path $certDir "lan-key.pem"
$stamp = Join-Path $certDir "lan.ip"
if (-not (Test-Path $cert) -or -not (Test-Path $stamp) -or ((Get-Content $stamp -Raw).Trim() -ne $Ip)) {
  & $mkcert -cert-file $cert -key-file $key localhost 127.0.0.1 $Ip | Out-Host
  Set-Content -Path $stamp -Value $Ip -NoNewline
}

Write-Host ""
Write-Host "Telefonda acin:  https://${Ip}:$Port" -ForegroundColor Green
Write-Host "Kok sertifika (telefona bir kez kurulur): $(Join-Path $caRoot 'rootCA.pem')" -ForegroundColor Green
Write-Host "Telefon ayni Wi-Fi'da olmali; Windows guvenlik duvari $Port portuna izin vermeli." -ForegroundColor Green
Write-Host ""

$env:DEV_ALLOWED_ORIGINS = $Ip
Set-Location $frontend
npx next dev -H 0.0.0.0 -p $Port --experimental-https --experimental-https-key $key --experimental-https-cert $cert
