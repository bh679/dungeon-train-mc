import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Dungeon Train dedicated-server installer. Run it from the folder it was unzipped into:
 *
 *   java Install.java
 *
 * It installs the NeoForge server this pack was built for, then downloads every mod listed in
 * server-mods.tsv into mods/, checking each file's sha512. Run it again after unzipping a newer
 * pack over this folder to update: mods an older pack installed are replaced or removed, and
 * jars you added yourself are left alone.
 *
 * It does not accept the Minecraft EULA for you and never touches your world or configs.
 *
 * Options: --cache <dir>  keep downloaded jars in <dir> and reuse them (used by the CI boot check)
 *          --no-neoforge  skip the NeoForge server install
 */
public final class Install {
    private static final String MANIFEST = "server-mods.tsv";
    /** The jars the last run installed, one path per line, so an update can remove stale ones. */
    private static final String STATE = ".dungeontrain-server-pack";
    private static final String USER_AGENT = "dungeon-train-server-pack-installer";
    private static final int REQUIRED_JAVA = 21;
    private static final int ATTEMPTS = 3;

    private static final List<String> ALLOWED_URL_PREFIXES = List.of(
            "https://cdn.modrinth.com/", "https://github.com/",
            "https://raw.githubusercontent.com/", "https://gitlab.com/");
    private static final Pattern MOD_PATH = Pattern.compile("^mods/[^/\\\\\\t\\r\\n]+\\.jar$");
    private static final Pattern SHA512 = Pattern.compile("^[0-9a-f]{128}$");
    private static final Pattern VERSION = Pattern.compile("^[0-9A-Za-z.+_-]+$");

    private record Mod(String path, long size, String sha512, String url) {}

    private record Manifest(String minecraft, String neoforge, String version, List<Mod> mods) {}

    private static final class InstallException extends Exception {
        InstallException(String message) {
            super(message);
        }
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (InstallException e) {
            System.err.println();
            System.err.println("INSTALL FAILED: " + e.getMessage());
            System.exit(1);
        } catch (IOException | InterruptedException e) {
            System.err.println();
            System.err.println("INSTALL FAILED: " + e);
            System.err.println("Check your internet connection and run the installer again; "
                    + "finished downloads are kept.");
            System.exit(1);
        }
    }

    private static void run(String[] args) throws IOException, InterruptedException, InstallException {
        Path cache = null;
        boolean installNeoForge = true;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--cache" -> {
                    if (i + 1 >= args.length) {
                        throw new InstallException("--cache needs a folder");
                    }
                    cache = Path.of(args[++i]).toAbsolutePath();
                }
                case "--no-neoforge" -> installNeoForge = false;
                default -> throw new InstallException("unknown option: " + args[i]);
            }
        }
        if (Runtime.version().feature() < REQUIRED_JAVA) {
            throw new InstallException("Java " + REQUIRED_JAVA + " or newer is required; this is Java "
                    + Runtime.version().feature() + ". Install Java " + REQUIRED_JAVA
                    + " (for example from https://adoptium.net) and run the installer again.");
        }

        Path root = Path.of("").toAbsolutePath();
        Path manifestFile = root.resolve(MANIFEST);
        if (!Files.isRegularFile(manifestFile)) {
            throw new InstallException(MANIFEST + " is not in " + root
                    + ". Run the installer from the folder the server pack was unzipped into.");
        }
        Manifest manifest = readManifest(manifestFile);
        System.out.println("Dungeon Train server pack " + manifest.version() + " (Minecraft "
                + manifest.minecraft() + ", NeoForge " + manifest.neoforge() + ", "
                + manifest.mods().size() + " mods)");

        HttpClient http = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30))
                .build();
        if (cache != null) {
            Files.createDirectories(cache);
        }

        if (installNeoForge) {
            installNeoForge(http, root, manifest.neoforge(), cache);
        }
        removeStaleMods(root, manifest);
        installMods(http, root, manifest, cache);
        writeState(root, manifest);
        writeStarterProperties(root);
        writeMemoryDefault(root);

        System.out.println();
        System.out.println("Installed. Next:");
        System.out.println("  1. Start the server once: run.sh (macOS, Linux) or run.bat (Windows).");
        System.out.println("  2. Read the Minecraft EULA, then set eula=true in eula.txt.");
        System.out.println("  3. Start it again.");
        System.out.println("Cheats get players kicked. To allow them, set playMode to FREE_PLAY in");
        System.out.println("config/dungeontrain-multiplayer-server.toml and restart.");
        System.out.println("Guide: https://github.com/bh679/dungeon-train-mc/blob/main/docs/guides/server.md");
    }

    private static Manifest readManifest(Path file) throws IOException, InstallException {
        Map<String, String> header = new LinkedHashMap<>();
        List<Mod> mods = new ArrayList<>();
        Set<String> seen = new TreeSet<>();
        int lineNumber = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            lineNumber++;
            if (line.isBlank()) {
                continue;
            }
            String[] cells = line.split("\t", -1);
            if (line.startsWith("#")) {
                if (cells.length == 2) {
                    header.put(cells[0].substring(1), cells[1]);
                }
                continue;
            }
            if (cells.length != 4) {
                throw new InstallException(MANIFEST + " line " + lineNumber + " is malformed");
            }
            String path = cells[0];
            String url = cells[3];
            long size;
            try {
                size = Long.parseLong(cells[1]);
            } catch (NumberFormatException e) {
                throw new InstallException(MANIFEST + " line " + lineNumber + ": bad size");
            }
            // The manifest decides what is written where, so nothing outside mods/ and no
            // unexpected host is accepted, even from a tampered file.
            if (!MOD_PATH.matcher(path).matches() || size <= 0 || !SHA512.matcher(cells[2]).matches()
                    || ALLOWED_URL_PREFIXES.stream().noneMatch(url::startsWith)) {
                throw new InstallException(MANIFEST + " line " + lineNumber + " is not allowed: " + path);
            }
            if (!seen.add(path.toLowerCase())) {
                throw new InstallException(MANIFEST + " lists " + path + " twice");
            }
            mods.add(new Mod(path, size, cells[2], url));
        }
        String minecraft = header.getOrDefault("minecraft", "");
        String neoforge = header.getOrDefault("neoforge", "");
        String version = header.getOrDefault("version", "");
        for (String value : List.of(minecraft, neoforge, version)) {
            if (!VERSION.matcher(value).matches()) {
                throw new InstallException(MANIFEST + " header is missing a version");
            }
        }
        if (mods.isEmpty()) {
            throw new InstallException(MANIFEST + " lists no mods");
        }
        return new Manifest(minecraft, neoforge, version, List.copyOf(mods));
    }

    private static void installNeoForge(HttpClient http, Path root, String version, Path cache)
            throws IOException, InterruptedException, InstallException {
        Path marker = root.resolve("libraries/net/neoforged/neoforge/" + version + "/unix_args.txt");
        if (Files.isRegularFile(marker)) {
            System.out.println("NeoForge " + version + " is already installed.");
            return;
        }
        String name = "neoforge-" + version + "-installer.jar";
        Path installer = cache != null ? cache.resolve(name) : root.resolve(name);
        if (!Files.isRegularFile(installer)) {
            System.out.println("Downloading NeoForge " + version + " ...");
            String url = "https://maven.neoforged.net/releases/net/neoforged/neoforge/" + version + "/" + name;
            Path part = installer.resolveSibling(name + ".part");
            download(http, url, part);
            Files.move(part, installer, StandardCopyOption.REPLACE_EXISTING);
        }
        System.out.println("Installing the NeoForge server (this takes a minute) ...");
        String java = ProcessHandle.current().info().command().orElse("java");
        Process process = new ProcessBuilder(java, "-jar", installer.toString(), "--installServer", root.toString())
                .directory(root.toFile())
                .redirectErrorStream(true)
                .redirectOutput(root.resolve("neoforge-install.log").toFile())
                .start();
        int exit = process.waitFor();
        if (exit != 0 || !Files.isRegularFile(marker)) {
            throw new InstallException("the NeoForge installer failed (exit " + exit
                    + "). See neoforge-install.log in this folder.");
        }
        if (cache == null) {
            Files.deleteIfExists(installer);
        }
        Files.deleteIfExists(root.resolve(name + ".log"));
    }

    /** Delete jars a previous run installed that this pack no longer lists. Owner-added jars stay. */
    private static void removeStaleMods(Path root, Manifest manifest) throws IOException {
        Path state = root.resolve(STATE);
        if (!Files.isRegularFile(state)) {
            return;
        }
        Set<String> wanted = new TreeSet<>();
        manifest.mods().forEach(mod -> wanted.add(mod.path()));
        for (String previous : Files.readAllLines(state, StandardCharsets.UTF_8)) {
            if (previous.isBlank() || wanted.contains(previous) || !MOD_PATH.matcher(previous).matches()) {
                continue;
            }
            if (Files.deleteIfExists(root.resolve(previous))) {
                System.out.println("  removed " + previous + " (not in this version)");
            }
        }
    }

    private static void installMods(HttpClient http, Path root, Manifest manifest, Path cache)
            throws IOException, InterruptedException, InstallException {
        Files.createDirectories(root.resolve("mods"));
        int index = 0;
        for (Mod mod : manifest.mods()) {
            index++;
            Path target = root.resolve(mod.path());
            String label = "[" + index + "/" + manifest.mods().size() + "] " + mod.path().substring("mods/".length());
            if (matches(target, mod)) {
                System.out.println(label + " ok");
                continue;
            }
            Path cached = cache != null ? cache.resolve(mod.sha512() + ".jar") : null;
            if (cached != null && matches(cached, mod)) {
                Files.copy(cached, target, StandardCopyOption.REPLACE_EXISTING);
                System.out.println(label + " from cache");
                continue;
            }
            System.out.println(label + " downloading (" + (mod.size() / 1024) + " KB)");
            Path part = target.resolveSibling(target.getFileName() + ".part");
            fetchVerified(http, mod, part);
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            if (cached != null) {
                Files.copy(target, cached, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

    private static void fetchVerified(HttpClient http, Mod mod, Path part)
            throws IOException, InterruptedException, InstallException {
        IOException last = null;
        for (int attempt = 1; attempt <= ATTEMPTS; attempt++) {
            try {
                download(http, mod.url(), part);
                if (matches(part, mod)) {
                    return;
                }
                last = new IOException("downloaded file does not match its expected size and sha512");
            } catch (IOException e) {
                last = e;
            }
            Files.deleteIfExists(part);
            if (attempt < ATTEMPTS) {
                Thread.sleep(2000L * attempt);
            }
        }
        throw new InstallException("could not download " + mod.path() + " from " + mod.url() + ": " + last);
    }

    private static void download(HttpClient http, String url, Path target) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", USER_AGENT)
                .timeout(Duration.ofMinutes(10))
                .GET()
                .build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = response.body()) {
            if (response.statusCode() != 200) {
                throw new IOException("HTTP " + response.statusCode() + " from " + url);
            }
            try (OutputStream out = Files.newOutputStream(target)) {
                in.transferTo(out);
            }
        }
    }

    private static boolean matches(Path file, Mod mod) throws IOException {
        return Files.isRegularFile(file) && Files.size(file) == mod.size() && sha512(file).equals(mod.sha512());
    }

    private static String sha512(Path file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-512");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        byte[] buffer = new byte[1 << 16];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void writeState(Path root, Manifest manifest) throws IOException {
        List<String> lines = manifest.mods().stream().map(Mod::path).toList();
        Files.write(root.resolve(STATE), lines, StandardCharsets.UTF_8);
    }

    /** A first install only. Riders on the moving train get kicked for flying without allow-flight. */
    private static void writeStarterProperties(Path root) throws IOException {
        Path properties = root.resolve("server.properties");
        if (Files.exists(properties)) {
            return;
        }
        Files.writeString(properties, "allow-flight=true\n", StandardCharsets.UTF_8);
        System.out.println("Wrote a starter server.properties (allow-flight=true).");
    }

    /** NeoForge's user_jvm_args.txt starts as comments only, which leaves Java's small default heap. */
    private static void writeMemoryDefault(Path root) throws IOException {
        Path jvmArgs = root.resolve("user_jvm_args.txt");
        if (!Files.isRegularFile(jvmArgs)) {
            return;
        }
        boolean hasSetting = Files.readAllLines(jvmArgs, StandardCharsets.UTF_8).stream()
                .anyMatch(line -> !line.isBlank() && !line.stripLeading().startsWith("#"));
        if (hasSetting) {
            return;
        }
        Files.writeString(jvmArgs, Files.readString(jvmArgs, StandardCharsets.UTF_8) + "\n-Xmx6G\n",
                StandardCharsets.UTF_8);
        System.out.println("Set the server's memory to 6 GB in user_jvm_args.txt (edit it to change).");
    }
}
