package com.gestionamateur.tpi.progav.web;

import com.gestionamateur.tpi.progav.dao.ConexionBD;
import com.gestionamateur.tpi.progav.modelo.SistemaLogs;
import io.javalin.Javalin;
import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.staticfiles.Location;
import io.javalin.rendering.FileRenderer;
import io.javalin.rendering.template.JavalinThymeleaf;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Punto de entrada y fabrica de infraestructura Web base (INC-2A) con Javalin + Thymeleaf.
 * Separa la construccion de la instancia Javalin ({@link #crearAplicacion()}) del arranque
 * operativo ({@link #main(String[])}) para permitir pruebas HTTP aisladas sin base de datos.
 */
public class TPIWebApp {

    public static final String ENV_WEB_HOST = "TPI_WEB_HOST";
    public static final String ENV_WEB_PORT = "TPI_WEB_PORT";
    public static final String HOST_POR_DEFECTO = "127.0.0.1";
    public static final int PUERTO_POR_DEFECTO = 7070;

    static final String ARCHIVO_LOG_WEB = "registro_torneo_web.log";
    private static final String HEALTH_JSON = "{\"status\":\"UP\",\"componente\":\"web\",\"modo\":\"APLICACION\"}";

    /** Parametros validados de enlace HTTP para el servidor embebido. */
    public record ConfiguracionServidor(String host, int port) {
    }

    public static void main(String[] args) {
        try {
            validarConfiguracionJdbcArranque();
        } catch (SQLException | IllegalStateException e) {
            System.err.println("[ERROR] Configuracion JDBC invalida o incompleta para modo APLICACION. "
                    + "Defina TPI_DB_URL distinta de TPI_TEST_DB_URL y de bases reservadas antes de iniciar.");
            System.exit(1);
            return;
        }

        try {
            SistemaLogs.configurarObligatorio(ARCHIVO_LOG_WEB);
        } catch (IOException | IllegalStateException | IllegalArgumentException e) {
            System.err.println("[ERROR] No se pudo inicializar la bitacora Web (" + e.getClass().getSimpleName() + ").");
            System.exit(1);
            return;
        }

        ConfiguracionServidor cfg;
        try {
            cfg = resolverConfiguracionServidor();
        } catch (IllegalArgumentException e) {
            System.err.println("[ERROR] " + e.getMessage());
            System.exit(1);
            return;
        }

        try {
            Javalin app = iniciarServidor(cfg);
            SistemaLogs.info(TPIWebApp.class,
                    "Infraestructura Web iniciada en http://" + cfg.host() + ":" + app.port());
        } catch (RuntimeException e) {
            System.err.println("[ERROR] No se pudo iniciar el servidor Web (" + e.getClass().getSimpleName() + ").");
            System.exit(1);
        }
    }

    /**
     * Construye la instancia Javalin de infraestructura base sin exigir variables JDBC ni iniciar el puerto.
     */
    public static Javalin crearAplicacion() {
        return crearAplicacion(crearThymeleafRenderer());
    }

    static Javalin crearAplicacion(FileRenderer fileRenderer) {
        return Javalin.create(config -> {
            config.fileRenderer(fileRenderer);
            config.staticFiles.add("/static", Location.CLASSPATH);

            config.routes.get("/health", ctx ->
                    ctx.status(200)
                            .contentType(ContentType.APPLICATION_JSON)
                            .result(HEALTH_JSON));

            config.routes.get("/", ctx -> ctx.render("infra/diagnostico", Map.of(
                    "titulo", "Diagnóstico de Infraestructura Web",
                    "estado", "Disponible",
                    "mensaje", "La infraestructura Web base (Javalin + Thymeleaf) se encuentra operativa.",
                    "componente", "Gestión de Torneos Amateur — Web SSR",
                    "motorPlantillas", "Thymeleaf 3.1.5 (UTF-8)",
                    "incremento", "INC-2A — Base Web"
            )));

            config.routes.error(400, ctx ->
                    renderErrorSeguro(ctx, 400, "Solicitud inválida",
                            "La solicitud recibida no tiene un formato válido."));
            config.routes.error(403, ctx ->
                    renderErrorSeguro(ctx, 403, "Acceso denegado",
                            "No cuenta con permisos para acceder a este recurso."));
            config.routes.error(404, ctx ->
                    renderErrorSeguro(ctx, 404, "Recurso no encontrado",
                            "La ruta solicitada no existe en la aplicación Web."));
            config.routes.error(500, ctx ->
                    renderErrorSeguro(ctx, 500, "Error interno del servidor",
                            "Ocurrió un error interno al procesar la solicitud."));

            config.routes.exception(Exception.class, (e, ctx) -> {
                SistemaLogs.warning(TPIWebApp.class,
                        "Excepcion no controlada en peticion Web (" + e.getClass().getSimpleName() + ")");
                // Javalin 7 ejecuta la fase ERROR luego de exception(); delegamos el render 500 a error(500)
                ctx.status(500);
            });
        });
    }

    static FileRenderer crearThymeleafRenderer() {
        return new JavalinThymeleaf(crearTemplateEngine());
    }

    static void validarConfiguracionJdbcArranque() throws SQLException {
        ConexionBD.activarModoAplicacion();
        ConexionBD.validarConfiguracion();
    }

    static ConfiguracionServidor resolverConfiguracionServidor() {
        return resolverConfiguracionServidor(
                leerEntornoOPropiedad(ENV_WEB_HOST),
                leerEntornoOPropiedad(ENV_WEB_PORT));
    }

    static ConfiguracionServidor resolverConfiguracionServidor(String hostRaw, String portRaw) {
        String host = HOST_POR_DEFECTO;
        if (hostRaw != null) {
            String hostLimpio = hostRaw.trim();
            if (hostLimpio.isEmpty() || hostLimpio.chars().anyMatch(Character::isWhitespace)) {
                throw new IllegalArgumentException("Host web invalido en " + ENV_WEB_HOST + ".");
            }
            host = hostLimpio;
        }

        int port = PUERTO_POR_DEFECTO;
        if (portRaw != null) {
            String portLimpio = portRaw.trim();
            if (portLimpio.isEmpty()) {
                throw new IllegalArgumentException("Puerto web invalido en " + ENV_WEB_PORT + ".");
            }
            try {
                port = Integer.parseInt(portLimpio);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Puerto web no numerico en " + ENV_WEB_PORT + ".");
            }
            if (port < 1 || port > 65535) {
                throw new IllegalArgumentException("El puerto web debe encontrarse entre 1 y 65535.");
            }
        }
        return new ConfiguracionServidor(host, port);
    }

    static Javalin iniciarServidor(ConfiguracionServidor cfg) {
        return iniciarServidor(cfg, Runtime.getRuntime()::addShutdownHook);
    }

    static Javalin iniciarServidor(ConfiguracionServidor cfg, Consumer<Thread> registradorShutdown) {
        Javalin app = crearAplicacion();
        app.start(cfg.host(), cfg.port());
        registradorShutdown.accept(new Thread(() -> detenerSilenciosamente(app), "tpi-web-shutdown"));
        return app;
    }

    private static TemplateEngine crearTemplateEngine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding("UTF-8");
        resolver.setTemplateMode(TemplateMode.HTML);

        TemplateEngine templateEngine = new TemplateEngine();
        templateEngine.setTemplateResolver(resolver);
        return templateEngine;
    }

    private static void renderErrorSeguro(Context ctx, int codigo, String titulo, String mensajeSeguro) {
        ctx.status(codigo);
        try {
            ctx.render("error", Map.of(
                    "codigo", codigo,
                    "titulo", titulo,
                    "mensaje", mensajeSeguro
            ));
        } catch (Exception fallbackError) {
            ctx.status(codigo).html(
                    "<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"utf-8\">"
                    + "<title>Error " + codigo + "</title></head>"
                    + "<body><main><h1>HTTP " + codigo + " - " + titulo + "</h1>"
                    + "<p>" + mensajeSeguro + "</p></main></body></html>");
        }
    }

    private static String leerEntornoOPropiedad(String clave) {
        String env = System.getenv(clave);
        if (env != null) {
            return env;
        }
        return System.getProperty(clave);
    }

    private static void detenerSilenciosamente(Javalin app) {
        try {
            app.stop();
        } catch (Exception ignored) {
            // Evitar excepciones durante el apagado de la JVM
        }
    }
}
