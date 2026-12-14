@echo off
setlocal
REM Build FileApexTsnet.exe, the userspace Tailscale node as a helper process of the desktop app.
REM Must compile from native/tsnet. The repo root is not a Go module.
set "ROOT=%~dp0..\.."
set "OUT=%ROOT%\windows\build\Tsnet"
if not exist "%OUT%" mkdir "%OUT%"
where go >nul 2>&1
if errorlevel 1 (
  echo go not found, Windows tsnet DLL was not built.
  exit /b 1
)
set "GOTOOLCHAIN=go1.27.4"
set "CGO_ENABLED=0"
set "GOOS=windows"
set "GOARCH=amd64"
pushd "%ROOT%\native\tsnet"
if errorlevel 1 exit /b 1
REM prepare_tsnet.py patches a copy of the downloaded Tailscale source, so the modules must be present first.
go mod download
if errorlevel 1 (
  popd
  exit /b 1
)
python prepare_tsnet.py go > "%TEMP%\fileapex-tsnet-ldflags.txt"
if errorlevel 1 (
  type "%TEMP%\fileapex-tsnet-ldflags.txt"
  popd
  exit /b 1
)
set /p LDFLAGS=<"%TEMP%\fileapex-tsnet-ldflags.txt"
REM prepare_tsnet.py patched a copy of Tailscale under build\tsnet-patched; build against it.
set "GOFLAGS=-modfile=%ROOT%\native\tsnet\build\tsnet-patched\tsnet.mod"
if not defined LDFLAGS (
  echo prepare_tsnet.py printed no linker flags.
  popd
  exit /b 1
)
go build -trimpath -ldflags "%LDFLAGS% -H=windowsgui" -o "%OUT%\FileApexTsnet.exe" .\cmd\tsnetd
set "CODE=%ERRORLEVEL%"
popd
if not "%CODE%"=="0" exit /b %CODE%
echo Built %OUT%\FileApexTsnet.exe
exit /b 0
