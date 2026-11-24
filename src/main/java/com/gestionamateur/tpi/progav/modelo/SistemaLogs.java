package com.gestionamateur.tpi.progav.modelo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

public class SistemaLogs {

    static final String ARCHIVO_POR_DEFECTO = "registro_torneo.log";
    static final String PROP_ARCHIVO_LOG = "tpi.log.archivo";

    private static Path archivoActivo = null;
    private static FileHandler handlerActivo = null;

    /**
     * Inicializa la bitacora usando la propiedad {@code tpi.log.archivo} si fue definida,
     * o {@code registro_torneo.log} por defecto (aplicacion Desktop), conservando tolerancia ante IOException.
     */
    public static synchronized void configurar() {
        String archivoPropiedad = System.getProperty(PROP_ARCHIVO_LOG);
        String destino = (archivoPropiedad != null && !archivoPropiedad.trim().isEmpty())
                ? archivoPropiedad.trim()
                : ARCHIVO_POR_DEFECTO;
        configurar(destino);
    }

    /**
     * Configura la bitacora sobre un unico archivo activo por JVM (modo compatible Desktop).
     * Repetir la llamada con una ruta equivalente es idempotente; solicitar un archivo distinto
     * dentro de la misma JVM falla explicitamente con {@link IllegalStateException}.
     */
    public static synchronized void configurar(String nombreArchivo) {
        try {
            configurarInterno(nombreArchivo, false);
        } catch (IOException ignored) {
            // Ya manejado en configurarInterno cuando propagarIo=false
        }
    }

    /**
     * Configura la bitacora de forma estricta (fail-closed para arranque Web), propagando {@link IOException}
     * si el archivo no puede abrirse para evitar iniciar sin registro.
     */
    public static synchronized void configurarObligatorio(String nombreArchivo) throws IOException {
        configurarInterno(nombreArchivo, true);
    }

    private static void configurarInterno(String nombreArchivo, boolean propagarIo) throws IOException {
        if (nombreArchivo == null || nombreArchivo.trim().isEmpty()) {
            throw new IllegalArgumentException("El nombre del archivo de log no puede ser nulo ni vacio.");
        }
        String rutaLimpia = nombreArchivo.trim();
        Path claveNormalizada;
        try {
            claveNormalizada = Path.of(rutaLimpia).toAbsolutePath().normalize();
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Ruta de archivo de log invalida.", e);
        }

        if (archivoActivo != null) {
            if (archivoActivo.equals(claveNormalizada)) {
                return;
            }
            throw new IllegalStateException("SistemaLogs ya inicializado con '" + archivoActivo
                    + "'; no se puede reconfigurar a '" + claveNormalizada + "' en la misma JVM.");
        }

        try {
            if (Files.isDirectory(claveNormalizada)) {
                throw new IOException("La ruta de bitacora apunta a un directorio y no a un archivo.");
            }
            FileHandler fileHandler = new FileHandler(rutaLimpia, true);
            fileHandler.setEncoding(StandardCharsets.UTF_8.name());
            fileHandler.setFormatter(new SimpleFormatter());
            Logger loggerGlobal = Logger.getLogger("");
            loggerGlobal.addHandler(fileHandler);
            handlerActivo = fileHandler;
            archivoActivo = claveNormalizada;
        } catch (IOException e) {
            if (propagarIo) {
                throw e;
            }
            System.out.println("Error al iniciar bitácora: " + e.getMessage());
        }
    }

    static synchronized void restablecerParaPruebas() {
        if (handlerActivo != null) {
            Logger.getLogger("").removeHandler(handlerActivo);
            handlerActivo.close();
            handlerActivo = null;
        }
        archivoActivo = null;
    }

    public static void info(Class<?> clazz, String mensaje) {
        Logger.getLogger(clazz.getName()).info(mensaje);
    }

    public static void warning(Class<?> clazz, String mensaje) {
        Logger.getLogger(clazz.getName()).warning(mensaje);
    }

    public static void severe(Class<?> clazz, String mensaje) {
        Logger.getLogger(clazz.getName()).severe(mensaje);
    }
}
