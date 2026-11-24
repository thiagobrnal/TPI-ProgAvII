@echo off
setlocal EnableDelayedExpansion
cd /d "%~dp0"
title TPI Programacion Avanzada II - Servidor Web (INC-2A)

echo ===============================================================================
echo  TPI Programacion Avanzada II - Infraestructura Web Base (Javalin + Thymeleaf)
echo  Sistema de Gestion de Torneos Amateur (E2)
echo ===============================================================================
echo.

set "JAVA_CMD=java"
if exist "%LOCALAPPDATA%\TPI-PA2\tools\jdk-17\bin\java.exe" (
    set "JAVA_CMD=%LOCALAPPDATA%\TPI-PA2\tools\jdk-17\bin\java.exe"
) else if defined JAVA_HOME (
    if exist "%JAVA_HOME%\bin\java.exe" (
        set "JAVA_CMD=%JAVA_HOME%\bin\java.exe"
    )
)

"!JAVA_CMD!" -XshowSettings:properties -version >nul 2>&1
if !errorlevel! neq 0 goto :java_version_indeterminada

set "JAVA_SPEC_VER="
set /a JAVA_SPEC_HITS=0
for /f "usebackq tokens=1,2* delims==" %%A in (`""!JAVA_CMD!" -XshowSettings:properties -version 2^>^&1 ^| findstr /R /C:"^ *java\.specification\.version *=""`) do (
    set "PROP_CLAVE="
    for /f "tokens=1*" %%K in ("%%A") do if "%%L"=="" set "PROP_CLAVE=%%K"
    if "!PROP_CLAVE!"=="java.specification.version" (
        set /a JAVA_SPEC_HITS+=1
        for /f "tokens=1*" %%V in ("%%B") do (
            if "%%W"=="" (
                if "%%C"=="" (
                    set "JAVA_SPEC_VER=%%V"
                ) else (
                    set "JAVA_SPEC_VER="
                )
            ) else (
                set "JAVA_SPEC_VER="
            )
        )
    )
)

if not "!JAVA_SPEC_HITS!"=="1" goto :java_version_indeterminada
if not defined JAVA_SPEC_VER goto :java_version_indeterminada
if "!JAVA_SPEC_VER:~0,1!"=="." goto :java_version_indeterminada
if "!JAVA_SPEC_VER:~-1!"=="." goto :java_version_indeterminada
if not "!JAVA_SPEC_VER:..=!"=="!JAVA_SPEC_VER!" goto :java_version_indeterminada
if not "!JAVA_SPEC_VER:|=!"=="!JAVA_SPEC_VER!" goto :java_version_indeterminada
if not "!JAVA_SPEC_VER:;=!"=="!JAVA_SPEC_VER!" goto :java_version_indeterminada
for /f "eol=| delims=0123456789." %%C in ("!JAVA_SPEC_VER!") do goto :java_version_indeterminada

set "SEG1="
set "SEG2="
for /f "tokens=1,2,* delims=." %%A in ("!JAVA_SPEC_VER!") do (
    set "SEG1=%%A"
    set "SEG2=%%B"
)
if not defined SEG1 goto :java_version_indeterminada
if not "!SEG1:~4,1!"=="" goto :java_version_indeterminada
if not "!SEG1!"=="0" if "!SEG1:~0,1!"=="0" goto :java_version_indeterminada

if "!SEG1!"=="1" (
    if not defined SEG2 goto :java_version_indeterminada
    if not "!SEG2:~4,1!"=="" goto :java_version_indeterminada
    if not "!SEG2!"=="0" if "!SEG2:~0,1!"=="0" goto :java_version_indeterminada
    set /a JAVA_MAJOR=SEG2
) else (
    set /a JAVA_MAJOR=SEG1
)

if !JAVA_MAJOR! LSS 17 (
    echo [ERROR] Se requiere Java 17 o superior. Version detectada: !JAVA_SPEC_VER!.
    echo.
    if not defined TPI_NO_PAUSE pause
    exit /b 1
)
goto :java_version_ok

:java_version_indeterminada
echo [ERROR] No fue posible verificar la version del ejecutable Java seleccionado. Se cancela el arranque por seguridad.
echo.
if not defined TPI_NO_PAUSE pause
exit /b 1

:java_version_ok

set "JAR_PATH="
set "LIB_DIR="
if exist "target\TPI-ProgAv-1.0-SNAPSHOT.jar" if exist "target\lib\*.jar" (
    set "JAR_PATH=target\TPI-ProgAv-1.0-SNAPSHOT.jar"
    set "LIB_DIR=target\lib"
)
if not defined JAR_PATH (
    if exist "TPI-ProgAv-1.0-SNAPSHOT.jar" if exist "lib\*.jar" (
        set "JAR_PATH=TPI-ProgAv-1.0-SNAPSHOT.jar"
        set "LIB_DIR=lib"
    )
)

if not defined JAR_PATH (
    echo [ERROR] No se encuentra el JAR empaquetado o su directorio de dependencias ^(target\lib^).
    echo         Ejecute 'mvn package -DskipTests' antes de iniciar la aplicacion Web.
    echo.
    if not defined TPI_NO_PAUSE pause
    exit /b 1
)

REM --------------------------------------------------------------------------
REM  Ejecucion segura (E2 / INC-1 -> INC-2A):
REM  La aplicacion Web conserva la politica fail-closed de Desktop: exige
REM  TPI_DB_URL explicita y rechaza coincidir con TPI_TEST_DB_URL.
REM --------------------------------------------------------------------------
if not defined TPI_DB_URL (
    echo [ERROR] No esta definida la variable de entorno TPI_DB_URL.
    echo.
    echo         La aplicacion Web exige una URL explicita de base de datos y no
    echo         aplica ningun valor por defecto. No se conectara a ninguna base
    echo         historica o reservada del proyecto.
    echo.
    echo         Defina TPI_DB_URL antes de iniciar, por ejemplo:
    echo             set "TPI_DB_URL=jdbc:postgresql://127.0.0.1:55432/<base_de_ejecucion>"
    echo.
    if not defined TPI_NO_PAUSE pause
    exit /b 1
)

set "TPI_DB_URL_SIN_ESPACIOS=!TPI_DB_URL: =!"
if not defined TPI_DB_URL_SIN_ESPACIOS (
    echo [ERROR] La variable de entorno TPI_DB_URL esta vacia.
    echo.
    if not defined TPI_NO_PAUSE pause
    exit /b 1
)

if defined TPI_TEST_DB_URL (
    if /I "!TPI_DB_URL!"=="!TPI_TEST_DB_URL!" (
        echo [ERROR] TPI_DB_URL coincide con TPI_TEST_DB_URL.
        echo         No esta permitido ejecutar la aplicacion Web contra la base de pruebas.
        echo.
        if not defined TPI_NO_PAUSE pause
        exit /b 1
    )
)

echo [INFO] Iniciando servidor Web en modo APLICACION con Java: !JAVA_CMD! (Java !JAVA_SPEC_VER!)
echo [INFO] Base de datos de destino configurada por TPI_DB_URL
echo [INFO] Classpath: %JAR_PATH%;%LIB_DIR%\*
echo.

"!JAVA_CMD!" -Dtpi.conexion.modo=aplicacion -cp "%JAR_PATH%;%LIB_DIR%\*" com.gestionamateur.tpi.progav.web.TPIWebApp
set "EXIT_CODE=%ERRORLEVEL%"
if %EXIT_CODE% NEQ 0 (
    echo.
    echo [ERROR] El servidor Web finalizo con codigo de error %EXIT_CODE%.
    if not defined TPI_NO_PAUSE pause
)

endlocal & exit /b %EXIT_CODE%
