package com.gestionamateur.tpi.progav.modelo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Logger;

@DisplayName("Configuracion independiente y concurrente de SistemaLogs")
class SistemaLogsWebTest {

    private String prevLogProp;

    @BeforeEach
    void prepararEstadoLimpio() {
        prevLogProp = System.getProperty("tpi.log.archivo");
        System.clearProperty("tpi.log.archivo");
        SistemaLogs.restablecerParaPruebas();
    }

    @AfterEach
    void limpiarEstado() {
        if (prevLogProp == null) {
            System.clearProperty("tpi.log.archivo");
        } else {
            System.setProperty("tpi.log.archivo", prevLogProp);
        }
        SistemaLogs.restablecerParaPruebas();
    }

    private static long contarFileHandlersEnRoot() {
        Handler[] handlers = Logger.getLogger("").getHandlers();
        return Arrays.stream(handlers).filter(h -> h instanceof FileHandler).count();
    }

    @Test
    @DisplayName("configurar(archivo) configura destino Web e ignora duplicados para el mismo archivo")
    void configurarWebEsIdempotenteParaElMismoArchivo(@TempDir Path tempDir) throws Exception {
        Path logWeb = tempDir.resolve("registro_torneo_web.log");
        long iniciales = contarFileHandlersEnRoot();

        SistemaLogs.configurar(logWeb.toString());
        SistemaLogs.configurar(logWeb.toString());

        assertEquals(iniciales + 1, contarFileHandlersEnRoot(),
                "Repetir configurar() con el mismo archivo no debe duplicar FileHandlers.");
        assertEquals("registro_torneo_web.log", logWeb.getFileName().toString());
        SistemaLogs.info(SistemaLogsWebTest.class, "Evento unitario Web");
        SistemaLogs.restablecerParaPruebas();

        String contenido = Files.readString(logWeb, StandardCharsets.UTF_8);
        assertTrue(contenido.contains("Evento unitario Web"));
    }

    @Test
    @DisplayName("Rechaza explicitamente una segunda configuracion incompatible en la misma JVM")
    void rechazaConfiguracionIncompatibleEnLaMismaJvm(@TempDir Path tempDir) {
        Path logDesktop = tempDir.resolve("registro_torneo.log");
        Path logWeb = tempDir.resolve("registro_torneo_web.log");

        SistemaLogs.configurar(logDesktop.toString());

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> SistemaLogs.configurar(logWeb.toString()));
        assertTrue(ex.getMessage().contains("registro_torneo"),
                "Debe informar explicitamente el conflicto de archivo activo.");
    }

    @Test
    @DisplayName("configurar() respeta propiedad tpi.log.archivo cuando esta definida")
    void configurarSinArgumentosUsaPropiedadSiEstaDefinida(@TempDir Path tempDir) throws Exception {
        Path logProp = tempDir.resolve("registro_torneo_web.log");
        System.setProperty(SistemaLogs.PROP_ARCHIVO_LOG, logProp.toString());

        SistemaLogs.configurar();
        SistemaLogs.info(SistemaLogsWebTest.class, "Evento via propiedad");
        SistemaLogs.restablecerParaPruebas();

        assertTrue(Files.readString(logProp, StandardCharsets.UTF_8).contains("Evento via propiedad"));
    }

    @Test
    @DisplayName("Rechaza nombre de archivo nulo o vacio")
    void rechazaNombreInvalido() {
        assertThrows(IllegalArgumentException.class, () -> SistemaLogs.configurar(null));
        assertThrows(IllegalArgumentException.class, () -> SistemaLogs.configurar("   "));
    }

    @Test
    @DisplayName("Ruta sintacticamente invalida lanza IllegalArgumentException sin dejar estado parcial")
    void rutaInvalidaLanzaIllegalArgumentExceptionSinEstadoParcial(@TempDir Path tempDir) {
        assertThrows(IllegalArgumentException.class, () -> SistemaLogs.configurar("ruta\0invalida.log"));
        assertThrows(IllegalArgumentException.class, () -> SistemaLogs.configurarObligatorio("ruta\0invalida.log"));

        long antes = contarFileHandlersEnRoot();
        Path valido = tempDir.resolve("recuperado_web.log");
        SistemaLogs.configurar(valido.toString());
        assertEquals(antes + 1, contarFileHandlersEnRoot());
        assertTrue(Files.exists(valido));
    }

    @Test
    @DisplayName("Equivalencia de rutas distingue variantes equivalentes en Windows sin duplicar handlers")
    void equivalenciaDeRutasEsIdempotenteEnWindows(@TempDir Path tempDir) throws Exception {
        Path base = tempDir.resolve("registro_torneo_web.log");
        Path varianteRelativa = tempDir.resolve("sub").resolve("..").resolve("registro_torneo_web.log");
        Files.createDirectories(tempDir.resolve("sub"));

        SistemaLogs.configurarObligatorio(base.toString());
        long trasPrimera = contarFileHandlersEnRoot();
        SistemaLogs.configurarObligatorio(varianteRelativa.toString());
        assertEquals(trasPrimera, contarFileHandlersEnRoot(), "Ruta normalizada equivalente debe ser idempotente.");

        boolean esWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        if (esWindows) {
            Path varianteMayusculas = tempDir.resolve("REGISTRO_TORNEO_WEB.LOG");
            SistemaLogs.configurarObligatorio(varianteMayusculas.toString());
            assertEquals(trasPrimera, contarFileHandlersEnRoot(),
                    "En Windows Path.equals reconoce equivalencia de mayusculas/minusculas.");
        }
    }

    @Test
    @DisplayName("configurarObligatorio falla explicitamente con IOException si no puede abrir destino mientras Desktop conserva tolerancia")
    void falloAperturaEsEstrictoEnWebYToleranteEnDesktop(@TempDir Path tempDir) throws Exception {
        Path directorioBloqueante = tempDir.resolve("registro_torneo_imposible.log");
        Files.createDirectory(directorioBloqueante);
        long handlersAntes = contarFileHandlersEnRoot();

        // Comportamiento historico Desktop: no lanza excepcion, no deja handler ni estado parcial
        SistemaLogs.configurar(directorioBloqueante.toString());
        assertEquals(handlersAntes, contarFileHandlersEnRoot());

        // Comportamiento estricto Web: propaga IOException y tampoco deja estado parcial
        assertThrows(IOException.class, () -> SistemaLogs.configurarObligatorio(directorioBloqueante.toString()));
        assertEquals(handlersAntes, contarFileHandlersEnRoot());

        // Tras fallar, sigue siendo posible configurar un archivo valido sin falso conflicto
        Path valido = tempDir.resolve("registro_torneo_web.log");
        SistemaLogs.configurarObligatorio(valido.toString());
        assertEquals(handlersAntes + 1, contarFileHandlersEnRoot());
    }

    @Test
    @DisplayName("Procesos JVM Desktop y Web simultaneos escriben sin colisiones ni archivos .log.1")
    void procesosDesktopYWebSimultaneosNoGeneranLogPuntoUno(@TempDir Path tempDir) throws Exception {
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("java.class.path");

        ProcessBuilder desktopPb = new ProcessBuilder(
                javaBin, "-cp", classpath,
                ProcesoLogDummy.class.getName(), "DESKTOP", "DEFAULT", "1500")
                .directory(tempDir.toFile())
                .redirectErrorStream(true);
        desktopPb.environment().remove("JAVA_TOOL_OPTIONS");
        desktopPb.environment().remove("JDK_JAVA_OPTIONS");
        desktopPb.environment().remove("_JAVA_OPTIONS");

        ProcessBuilder webPb = new ProcessBuilder(
                javaBin, "-cp", classpath,
                ProcesoLogDummy.class.getName(), "WEB", "registro_torneo_web.log", "1000")
                .directory(tempDir.toFile())
                .redirectErrorStream(true);
        webPb.environment().remove("JAVA_TOOL_OPTIONS");
        webPb.environment().remove("JDK_JAVA_OPTIONS");
        webPb.environment().remove("_JAVA_OPTIONS");

        Process desktop = null;
        Process web = null;
        try {
            desktop = desktopPb.start();
            Thread.sleep(350);
            web = webPb.start();

            assertTrue(desktop.waitFor(15, TimeUnit.SECONDS), "Proceso Desktop debe finalizar a tiempo");
            assertTrue(web.waitFor(15, TimeUnit.SECONDS), "Proceso Web debe finalizar a tiempo");
            assertEquals(0, desktop.exitValue(), new String(desktop.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals(0, web.exitValue(), new String(web.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } finally {
            if (web != null && web.isAlive()) {
                web.destroyForcibly();
                web.waitFor(2, TimeUnit.SECONDS);
            }
            if (desktop != null && desktop.isAlive()) {
                desktop.destroyForcibly();
                desktop.waitFor(2, TimeUnit.SECONDS);
            }
        }

        Path logDesktop = tempDir.resolve("registro_torneo.log");
        Path logWeb = tempDir.resolve("registro_torneo_web.log");
        assertTrue(Files.exists(logDesktop), "Desktop debe conservar registro_torneo.log");
        assertTrue(Files.exists(logWeb), "Web debe utilizar registro_torneo_web.log");

        assertTrue(Files.readString(logDesktop, StandardCharsets.UTF_8).contains("MSG_DESKTOP"));
        assertTrue(Files.readString(logWeb, StandardCharsets.UTF_8).contains("MSG_WEB"));

        List<String> archivos;
        try (var stream = Files.list(tempDir)) {
            archivos = stream
                    .map(p -> p.getFileName().toString())
                    .toList();
        }
        assertFalse(archivos.stream().anyMatch(n -> n.contains(".log.1")),
                "No deben generarse archivos .log.1 en ejecucion simultanea: " + archivos);
    }

    public static class ProcesoLogDummy {
        public static void main(String[] args) throws Exception {
            String etiqueta = args[0];
            String destino = args[1];
            long esperaMs = Long.parseLong(args[2]);
            if ("DEFAULT".equals(destino)) {
                SistemaLogs.configurar();
            } else {
                SistemaLogs.configurar(destino);
            }
            SistemaLogs.info(ProcesoLogDummy.class, "MSG_" + etiqueta);
            Thread.sleep(esperaMs);
        }
    }
}
