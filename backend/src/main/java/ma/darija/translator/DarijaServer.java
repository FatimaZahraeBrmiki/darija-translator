package ma.darija.translator;

import jakarta.security.auth.message.config.AuthConfigFactory;
import jakarta.servlet.ServletContext;
import org.apache.catalina.Context;
import org.apache.catalina.authenticator.BasicAuthenticator;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.util.descriptor.web.LoginConfig;
import org.apache.tomcat.util.descriptor.web.SecurityCollection;
import org.apache.tomcat.util.descriptor.web.SecurityConstraint;
import org.glassfish.jersey.servlet.ServletContainer;
import ma.darija.translator.api.HealthServlet;
import ma.darija.translator.api.HomeServlet;
import ma.darija.translator.api.TranslatorApplication;
import ma.darija.translator.config.AppConfig;
import ma.darija.translator.security.BasicJaspicAuthModule;
import ma.darija.translator.service.TranslationPrompt;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Embedded Tomcat launcher.
 *
 * <p>Security is configured programmatically exactly like a web.xml would: a security constraint protects
 * {@code /api/*}, the {@code user} role is required, and the HTTP Basic login configuration is present as a fallback.
 * A Jakarta Authentication {@link BasicJaspicAuthModule} is then registered dynamically with Tomcat's
 * {@link AuthConfigFactory}; Tomcat uses the JASPIC module for authentication instead of its built-in authenticator.</p>
 */
public final class DarijaServer implements AutoCloseable {

    private static final Logger LOGGER = Logger.getLogger(DarijaServer.class.getName());

    private final Tomcat tomcat;
    private final AppServices services;
    private final ServletContext servletContext;
    private final Path baseDir;
    private final int port;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final boolean jaspicRegistered;

    private DarijaServer(Tomcat tomcat, AppServices services, ServletContext servletContext, Path baseDir,
                         int port, boolean jaspicRegistered) {
        this.tomcat = tomcat;
        this.services = services;
        this.servletContext = servletContext;
        this.baseDir = baseDir;
        this.port = port;
        this.jaspicRegistered = jaspicRegistered;
    }

    public static DarijaServer start(AppConfig config) throws Exception {
        return start(config, config.port());
    }

    public static DarijaServer start(AppConfig config, int port) throws Exception {
        AppServices services = new AppServices(config);
        Path baseDir = Files.createTempDirectory("darija-translator-");
        Path webappDir = Files.createDirectories(baseDir.resolve("webapp"));

        Tomcat tomcat = new Tomcat();
        tomcat.setBaseDir(baseDir.toString());
        tomcat.setPort(port);
        tomcat.getConnector().setProperty("address", config.host());
        tomcat.getConnector().setURIEncoding("UTF-8");
        tomcat.getConnector().setProperty("connectionTimeout", "20000");

        Context context = tomcat.addContext("", webappDir.toString());
        configureSecurity(context);
        registerServlets(context, services);

        boolean jaspicRegistered = false;
        try {
            tomcat.start();
            ServletContext servletContext = context.getServletContext();
            String registrationId = AuthConfigFactory.getFactory()
                    .registerServerAuthModule(new BasicJaspicAuthModule(services.credentials(), services.corsPolicy()),
                            servletContext);
            jaspicRegistered = true;
            LOGGER.info("JASPIC ServerAuthModule registered (id=" + registrationId + ")");

            int actualPort = tomcat.getConnector().getLocalPort();
            LOGGER.info("Darija Translator started on port " + actualPort + " (" + config.describe() + ")");
            return new DarijaServer(tomcat, services, servletContext, baseDir, actualPort, jaspicRegistered);
        } catch (Exception e) {
            try {
                tomcat.stop();
            } catch (Exception ignored) {
                // best effort cleanup
            }
            try {
                tomcat.destroy();
            } catch (Exception ignored) {
                // best effort cleanup
            }
            deleteRecursively(baseDir);
            throw e;
        }
    }

    private static void configureSecurity(Context context) {
        SecurityConstraint constraint = new SecurityConstraint();
        constraint.setDisplayName("Darija Translator API");
        constraint.setAuthConstraint(true);
        constraint.addAuthRole("user");

        SecurityCollection collection = new SecurityCollection("api", "Protected REST API");
        collection.addPattern("/api/*");
        // No explicit method list: the constraint covers every HTTP method on /api/*.
        constraint.addCollection(collection);
        context.addConstraint(constraint);
        context.addSecurityRole("user");
        context.setLoginConfig(new LoginConfig("BASIC", "Darija Translator", null, null));

        // A programmatic LoginConfig alone does not install the security valve: Tomcat normally creates it from
        // web.xml through ContextConfig. Add the authenticator explicitly. AuthenticatorBase detects the JASPIC
        // provider registered at startup and delegates all authentication to our ServerAuthModule.
        BasicAuthenticator authenticator = new BasicAuthenticator();
        // Browsers never send credentials on CORS preflight requests; let Tomcat pass them through to the CORS filter.
        authenticator.setAllowCorsPreflight("always");
        context.getPipeline().addValve(authenticator);
    }

    private static void registerServlets(Context context, AppServices services) {
        Tomcat.addServlet(context, "home", new HomeServlet());
        context.addServletMappingDecoded("", "home");
        context.addServletMappingDecoded("/index.html", "home");

        Tomcat.addServlet(context, "health", new HealthServlet(services));
        context.addServletMappingDecoded("/health", "health");

        Tomcat.addServlet(context, "jersey", new ServletContainer(new TranslatorApplication(services)));
        context.addServletMappingDecoded("/api/*", "jersey");
    }

    public int port() {
        return port;
    }

    public AppServices services() {
        return services;
    }

    public String baseUrl() {
        return "http://localhost:" + port;
    }

    public void await() {
        tomcat.getServer().await();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        if (jaspicRegistered) {
            try {
                AuthConfigFactory.getFactory().removeServerAuthModule(servletContext);
            } catch (Exception e) {
                LOGGER.log(Level.FINE, "Unable to remove the JASPIC module", e);
            }
        }
        try {
            tomcat.stop();
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Error while stopping Tomcat", e);
        }
        try {
            tomcat.destroy();
        } catch (Exception e) {
            LOGGER.log(Level.FINE, "Error while destroying Tomcat", e);
        }
        deleteRecursively(baseDir);
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (var paths = Files.walk(root)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best effort cleanup of the temporary Tomcat directory
                }
            });
        } catch (IOException ignored) {
            // best effort cleanup
        }
    }

    public static void main(String[] args) {
        int portOverride = -1;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--port") && i + 1 < args.length) {
                portOverride = Integer.parseInt(args[++i]);
            } else if (arg.startsWith("--port=")) {
                portOverride = Integer.parseInt(arg.substring("--port=".length()));
            } else if (arg.equals("--help") || arg.equals("-h")) {
                System.out.println("Usage: java -jar darija-translator-service-all.jar [--port 8080]");
                return;
            }
        }

        try {
            AppConfig config = AppConfig.load();
            DarijaServer server = start(config, portOverride >= 0 ? portOverride : config.port());
            Runtime.getRuntime().addShutdownHook(new Thread(server::close, "darija-shutdown"));
            printBanner(server);
            server.await();
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Unable to start Darija Translator", e);
            System.exit(1);
        }
    }

    private static void printBanner(DarijaServer server) {
        AppServices services = server.services();
        String authHint = AppConfig.DEFAULT_USERS.equals(services.config().usersSpec())
                ? "demo account: darija / darija123 (change DARIJA_USERS in production)"
                : services.credentials().size() + " configured user(s)";
        System.out.println();
        System.out.println("============================================================");
        System.out.println("  Darija Translator Service is running");
        System.out.println("------------------------------------------------------------");
        System.out.println("  Demo page : " + server.baseUrl() + "/");
        System.out.println("  Health    : " + server.baseUrl() + "/health");
        System.out.println("  Translate : POST " + server.baseUrl() + "/api/translator/translate");
        System.out.println("  Info      : GET  " + server.baseUrl() + "/api/translator/info");
        System.out.println("  Provider  : " + services.providerSummary());
        System.out.println("  Prompt    : " + TranslationPrompt.VERSION);
        if ("offline-demo".equals(services.primaryService().providerName())) {
            System.out.println("  Quality   : offline phrasebook only - set GEMINI_API_KEY for LLM translation");
        }
        System.out.println("  Auth      : HTTP Basic / JASPIC - " + authHint);
        System.out.println("------------------------------------------------------------");
        System.out.println("  Press Ctrl+C to stop");
        System.out.println("============================================================");
        System.out.println();
    }
}
