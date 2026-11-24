package com.gestionamateur.tpi.progav.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.gestionamateur.tpi.progav.dao.ConexionBD;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.ForbiddenResponse;
import io.javalin.rendering.FileRenderer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@DisplayName("Infraestructura Web base Javalin + Thymeleaf (INC-2A)")
class TPIWebAppTest {

    private String prevModo;
    private String prevDbUrl;
    private String prevTestDbUrl;

    @BeforeEach
    void limpiarEstadoConexion() {
        prevModo = System.getProperty(ConexionBD.PROP_MODO_EJECUCION);
        prevDbUrl = System.getProperty(ConexionBD.ENV_DB_URL);
        prevTestDbUrl = System.getProperty(ConexionBD.ENV_TEST_DB_URL);
        System.clearProperty(ConexionBD.PROP_MODO_EJECUCION);
        System.clearProperty(ConexionBD.ENV_DB_URL);
        System.clearProperty(ConexionBD.ENV_TEST_DB_URL);
        ConexionBD.restablecerModoPorDefecto();
    }

    @AfterEach
    void restaurarEstadoConexion() {
        restaurar(ConexionBD.PROP_MODO_EJECUCION, prevModo);
        restaurar(ConexionBD.ENV_DB_URL, prevDbUrl);
        restaurar(ConexionBD.ENV_TEST_DB_URL, prevTestDbUrl);
        ConexionBD.restablecerModoPorDefecto();
    }

    private static void restaurar(String clave, String valor) {
        if (valor == null) {
            System.clearProperty(clave);
        } else {
            System.setProperty(clave, valor);
        }
    }

    private static HttpClient crearCliente() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
    }

    @Test
    @DisplayName("crearAplicacion no exige TPI_DB_URL ni BD y arranca en puerto 0")
    void crearAplicacionArrancaEnPuertoCeroSinDb() throws Exception {
        Javalin app = TPIWebApp.crearAplicacion();
        try {
            app.start("127.0.0.1", 0);
            int puerto = app.port();
            assertTrue(puerto > 0, "Debe asignar un puerto dinamico valido");

            HttpResponse<String> resp = crearCliente().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + puerto + "/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertEquals(200, resp.statusCode());
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("GET /health responde 200 JSON de liveness sin exponer datos sensibles")
    void healthDevuelve200JsonLiveness() throws Exception {
        Javalin app = TPIWebApp.crearAplicacion();
        try {
            app.start("127.0.0.1", 0);
            HttpResponse<String> resp = crearCliente().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/health")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertEquals(200, resp.statusCode());
            String contentType = resp.headers().firstValue("Content-Type").orElse("");
            assertTrue(contentType.contains("application/json"), "Content-Type inesperado: " + contentType);
            String body = resp.body();
            assertTrue(body.contains("\"status\":\"UP\""), body);
            assertTrue(body.contains("\"componente\":\"web\""), body);
            assertTrue(body.contains("\"modo\":\"APLICACION\""), body);
            assertFalse(body.toLowerCase().contains("jdbc:"), body);
            assertFalse(body.toLowerCase().contains("password"), body);
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("GET / renderiza pagina de diagnostico Thymeleaf en UTF-8 con enlace al CSS")
    void inicioRenderizaDiagnosticoUtf8() throws Exception {
        Javalin app = TPIWebApp.crearAplicacion();
        try {
            app.start("127.0.0.1", 0);
            HttpResponse<String> resp = crearCliente().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertEquals(200, resp.statusCode());
            String contentType = resp.headers().firstValue("Content-Type").orElse("");
            assertTrue(contentType.contains("text/html"), "Content-Type inesperado: " + contentType);
            String html = resp.body();
            assertTrue(html.contains("<html lang=\"es\""), html);
            assertTrue(html.contains("/css/diagnostico.css"), html);
            assertTrue(html.contains("Diagnóstico"), "Debe conservar acentos UTF-8");
            assertTrue(html.contains("Gestión"), "Debe conservar caracteres UTF-8");
            assertFalse(html.toLowerCase().contains("jdbc:"), "No debe exponer URLs JDBC");
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("GET /css/diagnostico.css sirve recurso estatico desde classpath")
    void recursoEstaticoCssResponde200() throws Exception {
        Javalin app = TPIWebApp.crearAplicacion();
        try {
            app.start("127.0.0.1", 0);
            HttpResponse<String> resp = crearCliente().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/css/diagnostico.css")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertEquals(200, resp.statusCode());
            String contentType = resp.headers().firstValue("Content-Type").orElse("");
            assertTrue(contentType.contains("text/css"), "Content-Type inesperado: " + contentType);
            assertFalse(resp.body().isBlank());
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("Errores HTTP 400, 403, 404 y 500 devuelven HTML seguro sin stacktraces ni secretos")
    void erroresHttpNoExponenInformacionInterna() throws Exception {
        Javalin app = TPIWebApp.crearAplicacion();
        app.unsafe.routes.get("/__test_400", ctx -> {
            throw new BadRequestResponse("detalle_interno_400");
        });
        app.unsafe.routes.get("/__test_403", ctx -> {
            throw new ForbiddenResponse("detalle_interno_403");
        });
        app.unsafe.routes.get("/__test_500", ctx -> {
            throw new IllegalStateException("secreto_interno jdbc:postgresql://127.0.0.1:55432/privada");
        });

        try {
            app.start("127.0.0.1", 0);
            HttpClient client = crearCliente();
            String base = "http://127.0.0.1:" + app.port();

            for (int[] caso : new int[][]{{400}, {403}, {404}, {500}}) {
                int codigo = caso[0];
                String path = codigo == 404 ? "/ruta-inexistente-inc2a" : "/__test_" + codigo;
                HttpResponse<String> resp = client.send(
                        HttpRequest.newBuilder(URI.create(base + path)).GET().build(),
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                assertEquals(codigo, resp.statusCode(), "Codigo esperado para " + path);
                String body = resp.body();
                assertTrue(body.contains(String.valueOf(codigo)), "Debe informar codigo " + codigo);
                assertTrue(body.contains("status-badge--error"), "Debe renderizar plantilla error.html");
                assertTrue(body.contains("Volver al inicio"), "Debe incluir enlace de retorno de error.html");
                assertFalse(body.contains("IllegalStateException"), body);
                assertFalse(body.contains("BadRequestResponse"), body);
                assertFalse(body.contains("detalle_interno"), body);
                assertFalse(body.contains("secreto_interno"), body);
                assertFalse(body.contains("jdbc:postgresql"), body);
                assertFalse(body.contains("at com."), body);
            }
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("Valida host y puerto de servidor con valores por defecto y rechazo de entradas invalidas")
    void validaHostYPuertoDeServidor() {
        TPIWebApp.ConfiguracionServidor def = TPIWebApp.resolverConfiguracionServidor(null, null);
        assertEquals("127.0.0.1", def.host());
        assertEquals(7070, def.port());

        TPIWebApp.ConfiguracionServidor custom = TPIWebApp.resolverConfiguracionServidor("0.0.0.0", "8085");
        assertEquals("0.0.0.0", custom.host());
        assertEquals(8085, custom.port());

        assertThrows(IllegalArgumentException.class, () -> TPIWebApp.resolverConfiguracionServidor("", "7070"));
        assertThrows(IllegalArgumentException.class, () -> TPIWebApp.resolverConfiguracionServidor("host invalido", "7070"));
        assertThrows(IllegalArgumentException.class, () -> TPIWebApp.resolverConfiguracionServidor("127.0.0.1", "0"));
        assertThrows(IllegalArgumentException.class, () -> TPIWebApp.resolverConfiguracionServidor("127.0.0.1", "65536"));
        assertThrows(IllegalArgumentException.class, () -> TPIWebApp.resolverConfiguracionServidor("127.0.0.1", "no-numero"));
    }

    @Test
    @DisplayName("Excepcion no controlada 500 renderiza error.html una sola vez")
    void excepcion500RenderizaUnaSolaVez() throws Exception {
        AtomicInteger renderCount = new AtomicInteger(0);
        FileRenderer baseRenderer = TPIWebApp.crearThymeleafRenderer();
        FileRenderer espia = (filePath, model, ctx) -> {
            if ("error".equals(filePath)) {
                renderCount.incrementAndGet();
            }
            return baseRenderer.render(filePath, model, ctx);
        };

        Javalin app = TPIWebApp.crearAplicacion(espia);
        app.unsafe.routes.get("/__test_500_unico", ctx -> {
            throw new IllegalStateException("secreto_interno jdbc:postgresql://127.0.0.1:59999/privada");
        });

        try {
            app.start("127.0.0.1", 0);
            HttpResponse<String> resp = crearCliente().send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + app.port() + "/__test_500_unico")).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            assertEquals(500, resp.statusCode());
            assertEquals(1, renderCount.get(), "error.html debe renderizarse exactamente una vez por peticion 500.");
            String body = resp.body();
            assertTrue(body.contains("status-badge--error"), body);
            assertFalse(body.contains("secreto_interno"), body);
            assertFalse(body.contains("IllegalStateException"), body);
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("Shutdown hook no se registra si falla bind y se registra tras arranque exitoso")
    void shutdownHookSoloTrasArranqueExitoso() throws Exception {
        List<Thread> hooksFallidos = new ArrayList<>();
        try (ServerSocket socketOcupado = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            int puertoOcupado = socketOcupado.getLocalPort();
            assertThrows(RuntimeException.class, () -> TPIWebApp.iniciarServidor(
                    new TPIWebApp.ConfiguracionServidor("127.0.0.1", puertoOcupado),
                    hooksFallidos::add));
        }
        assertTrue(hooksFallidos.isEmpty(), "No debe registrarse shutdown hook si el puerto falla al iniciar.");

        List<Thread> hooksExitosos = new ArrayList<>();
        Javalin app = TPIWebApp.iniciarServidor(
                new TPIWebApp.ConfiguracionServidor("127.0.0.1", 0),
                hooksExitosos::add);
        try {
            assertEquals(1, hooksExitosos.size(), "Debe registrarse exactamente un shutdown hook tras el arranque.");
            assertTrue(app.port() > 0);
            hooksExitosos.get(0).run();
            assertTrue(app.jettyServer().server().isStopped(), "El shutdown hook debe detener Jetty limpiamente.");
        } finally {
            app.stop();
        }
    }

    @Test
    @DisplayName("Validacion JDBC en proceso aislado es determinista aunque el padre herede TPI_DB_URL")
    void validacionJdbcAisladaDeVariablesDelProcesoPadre(@TempDir Path tempDir) throws Exception {
        ResultadoSubproceso sinConfig = ejecutarSubprocesoJdbc(tempDir, "SIN_CONFIG", Map.of());
        assertEquals(0, sinConfig.exitCode(), sinConfig.stderr() + "\n" + sinConfig.stdout());
        assertTrue(sinConfig.stdout().contains("SIN_CONFIG:RECHAZADO_SQLEXCEPTION"), sinConfig.stdout());

        ResultadoSubproceso validaSinPg = ejecutarSubprocesoJdbc(tempDir, "CON_URL_SINTETICA",
                Map.of(ConexionBD.ENV_DB_URL, "jdbc:postgresql://127.0.0.1:59999/tpi_pa2_sintetica_local"));
        assertEquals(0, validaSinPg.exitCode(), validaSinPg.stderr() + "\n" + validaSinPg.stdout());
        assertTrue(validaSinPg.stdout().contains("CON_URL_SINTETICA:ACEPTADO"), validaSinPg.stdout());

        ResultadoSubproceso colision = ejecutarSubprocesoJdbc(tempDir, "COLISION_TEST", Map.of(
                ConexionBD.ENV_DB_URL, "jdbc:postgresql://127.0.0.1:59999/tpi_pa2_misma_base",
                ConexionBD.ENV_TEST_DB_URL, "jdbc:postgresql://127.0.0.1:59999/tpi_pa2_misma_base"));
        assertEquals(0, colision.exitCode(), colision.stderr() + "\n" + colision.stdout());
        assertTrue(colision.stdout().contains("COLISION_TEST:RECHAZADO_SQLEXCEPTION"), colision.stdout());
    }

    @Test
    @DisplayName("TPIWebApp.main falla cerrado sin TPI_DB_URL y no imprime URLs ni credenciales")
    void mainSinTpiDbUrlFallaCerradoEnProcesoAislado(@TempDir Path tempDir) throws Exception {
        ResultadoSubproceso res = ejecutarSubprocesoMain(tempDir, Map.of());
        assertEquals(1, res.exitCode(), "main() debe finalizar con codigo 1 cuando falta TPI_DB_URL");
        assertTrue(res.stderr().contains("[ERROR]"), res.stderr());
        assertFalse(res.stderr().toLowerCase().contains("jdbc:"), res.stderr());
        assertFalse(res.stderr().toLowerCase().contains("password"), res.stderr());
    }

    @Test
    @DisplayName("TPIWebApp.main falla cerrado si no puede inicializar registro_torneo_web.log")
    void mainFallaCerradoSiLogWebNoPuedeAbrirse(@TempDir Path tempDir) throws Exception {
        Files.createDirectory(tempDir.resolve("registro_torneo_web.log"));
        int puertoLibre;
        try (ServerSocket socketLibre = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            puertoLibre = socketLibre.getLocalPort();
        }
        ResultadoSubproceso res = ejecutarSubprocesoMain(tempDir, Map.of(
                ConexionBD.ENV_DB_URL, "jdbc:postgresql://127.0.0.1:59999/tpi_pa2_sintetica_local",
                TPIWebApp.ENV_WEB_HOST, "127.0.0.1",
                TPIWebApp.ENV_WEB_PORT, String.valueOf(puertoLibre)));
        assertEquals(1, res.exitCode(), "main() no debe abrir el servidor Web si falla su log obligatorio.");
        assertTrue(res.stderr().contains("[ERROR]"), res.stderr());
        assertTrue(res.stderr().contains("No se pudo inicializar la bitacora Web"), res.stderr());
    }

    private static ResultadoSubproceso ejecutarSubprocesoJdbc(Path workDir, String modo, Map<String, String> envExtra)
            throws Exception {
        return lanzarJavaAislado(workDir, ProcesoValidacionJdbcHelper.class.getName(), List.of(modo), envExtra);
    }

    private static ResultadoSubproceso ejecutarSubprocesoMain(Path workDir, Map<String, String> envExtra)
            throws Exception {
        return lanzarJavaAislado(workDir, TPIWebApp.class.getName(), List.of(), envExtra);
    }

    private static ResultadoSubproceso lanzarJavaAislado(Path workDir, String mainClass, List<String> args,
                                                         Map<String, String> envExtra) throws Exception {
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = System.getProperty("java.class.path");

        List<String> comando = new ArrayList<>();
        comando.add(javaBin);
        comando.add("-cp");
        comando.add(classpath);
        comando.add(mainClass);
        comando.addAll(args);

        Path outFile = Files.createTempFile(workDir, "child-out-", ".txt");
        Path errFile = Files.createTempFile(workDir, "child-err-", ".txt");

        ProcessBuilder pb = new ProcessBuilder(comando)
                .directory(workDir.toFile())
                .redirectOutput(outFile.toFile())
                .redirectError(errFile.toFile());

        Map<String, String> env = pb.environment();
        for (String clave : List.of(
                ConexionBD.ENV_DB_URL,
                ConexionBD.ENV_DB_USER,
                ConexionBD.ENV_DB_PASSWORD,
                ConexionBD.ENV_TEST_DB_URL,
                ConexionBD.ENV_TEST_DB_USER,
                ConexionBD.ENV_TEST_DB_PASSWORD,
                "JAVA_TOOL_OPTIONS",
                "JDK_JAVA_OPTIONS",
                "_JAVA_OPTIONS")) {
            env.remove(clave);
        }
        env.putAll(envExtra);

        Process p = pb.start();
        try {
            boolean finalizado = p.waitFor(15, TimeUnit.SECONDS);
            if (!finalizado) {
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
                throw new AssertionError("Subproceso aislado excedio timeout de 15s: " + mainClass);
            }
            String stdout = Files.readString(outFile, StandardCharsets.UTF_8);
            String stderr = Files.readString(errFile, StandardCharsets.UTF_8);
            return new ResultadoSubproceso(p.exitValue(), stdout, stderr);
        } finally {
            if (p.isAlive()) {
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
            }
            Files.deleteIfExists(outFile);
            Files.deleteIfExists(errFile);
        }
    }

    private record ResultadoSubproceso(int exitCode, String stdout, String stderr) {
    }

    public static class ProcesoValidacionJdbcHelper {
        public static void main(String[] args) {
            String modo = args[0];
            if (System.getenv(ConexionBD.ENV_TEST_DB_URL) != null
                    && !"COLISION_TEST".equals(modo)) {
                System.err.println("Entorno contaminado con TPI_TEST_DB_URL");
                System.exit(3);
                return;
            }
            if ("SIN_CONFIG".equals(modo)
                    && (System.getenv(ConexionBD.ENV_DB_URL) != null
                    || System.getProperty(ConexionBD.ENV_DB_URL) != null
                    || System.getProperty(ConexionBD.ENV_TEST_DB_URL) != null)) {
                System.err.println("Entorno contaminado en SIN_CONFIG");
                System.exit(3);
                return;
            }

            try {
                TPIWebApp.validarConfiguracionJdbcArranque();
                if ("CON_URL_SINTETICA".equals(modo)) {
                    System.out.println("CON_URL_SINTETICA:ACEPTADO");
                    System.exit(0);
                } else {
                    System.err.println("Se esperaba rechazo SQLException en modo " + modo);
                    System.exit(2);
                }
            } catch (SQLException e) {
                if ("SIN_CONFIG".equals(modo) || "COLISION_TEST".equals(modo)) {
                    System.out.println(modo + ":RECHAZADO_SQLEXCEPTION");
                    System.exit(0);
                } else {
                    System.err.println("Rechazo inesperado en " + modo + ": " + e.getClass().getSimpleName());
                    System.exit(2);
                }
            }
        }
    }
}
