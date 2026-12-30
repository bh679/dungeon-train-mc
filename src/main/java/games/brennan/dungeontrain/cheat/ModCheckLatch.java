package games.brennan.dungeontrain.cheat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * What a guest's game was caught with on this run, kept on the player so leaving and coming back
 * without it does not clear the answer ({@link ClientModIntegrity}).
 *
 * <p>It keeps <b>which</b> mods and files, not a yes or no: every judgement runs on the guest's
 * current report plus these, against the lists as they are now. So a mod that is approved later
 * stops costing by itself, and nothing here ever needs un-latching by hand.</p>
 *
 * <p>Immutable. Bounded: at most {@link #MAX} mods and {@link #MAX} files are kept.</p>
 *
 * @param mods  mod id to version, as reported
 * @param files the flagged files
 */
public record ModCheckLatch(Map<String, String> mods, List<File> files) {

    static final int MAX = 32;

    public static final ModCheckLatch EMPTY = new ModCheckLatch(Map.of(), List.of());

    /** {@code carrierSha1} is empty for a file installed as itself. */
    public record File(String fileName, String sha1, String carrierSha1, List<String> modIds) {
        public File {
            modIds = List.copyOf(modIds);
        }

        static final Codec<File> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(File::fileName),
            Codec.STRING.fieldOf("sha1").forGetter(File::sha1),
            Codec.STRING.optionalFieldOf("carrier", "").forGetter(File::carrierSha1),
            Codec.STRING.listOf().optionalFieldOf("ids", List.of()).forGetter(File::modIds)
        ).apply(i, File::new));

        ModFileFingerprint fingerprint() {
            return new ModFileFingerprint(fileName, 0L, sha1, 0L, modIds, List.of(),
                carrierSha1.isEmpty() ? null : carrierSha1, null);
        }
    }

    public static final Codec<ModCheckLatch> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("mods", Map.of()).forGetter(ModCheckLatch::mods),
        File.CODEC.listOf().optionalFieldOf("files", List.of()).forGetter(ModCheckLatch::files)
    ).apply(i, ModCheckLatch::new));

    public ModCheckLatch {
        // LinkedHashMap first so the kept order is the order things were caught in.
        mods = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(mods));
        files = List.copyOf(files);
    }

    public boolean isEmpty() {
        return mods.isEmpty() && files.isEmpty();
    }

    /**
     * Pure: the report the guest is judged on, which is what they sent now plus what is kept here.
     * {@code current} may be null (nothing sent yet); the result is then this latch alone, and
     * {@code scanned} so the kept files are read as a whole list.
     */
    ClientModIntegrity.Report applyTo(ClientModIntegrity.Report current) {
        if (isEmpty() && current != null) return current;
        Map<String, String> allMods = new LinkedHashMap<>(mods);
        List<ModFileFingerprint> allFiles = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        if (current != null) {
            allMods.putAll(current.mods());
            for (ModFileFingerprint f : current.files()) {
                allFiles.add(f);
                seen.add(f.sha1());
            }
        }
        for (File f : files) {
            if (seen.add(f.sha1())) allFiles.add(f.fingerprint());
        }
        return new ClientModIntegrity.Report(current == null || current.scanned(), allMods, allFiles);
    }

    /**
     * Pure: this latch plus whatever in {@code report} costs the run right now. Each mod and file is
     * judged by itself with {@code judge}, so only the offenders are kept, never the whole list.
     * Returns {@code this} when nothing new was found.
     */
    ModCheckLatch plus(ClientModIntegrity.Report report,
                       Function<ClientModIntegrity.Report, ClientModIntegrity.Verdict> judge,
                       boolean enforceIds, boolean enforceHashes) {
        Map<String, String> outMods = new LinkedHashMap<>(mods);
        List<File> outFiles = new ArrayList<>(files);
        for (Map.Entry<String, String> e : report.mods().entrySet()) {
            if (outMods.size() >= MAX) break;
            if (outMods.containsKey(e.getKey())) continue;
            ClientModIntegrity.Verdict v = judge.apply(
                new ClientModIntegrity.Report(true, Map.of(e.getKey(), e.getValue()), List.of()));
            if (!v.cheat().isEmpty() || (enforceIds && !v.unapproved().isEmpty())) {
                outMods.put(e.getKey(), e.getValue());
            }
        }
        if (enforceHashes) {
            for (ModFileFingerprint f : report.files()) {
                if (outFiles.size() >= MAX) break;
                if (f.sha1() == null || outFiles.stream().anyMatch(k -> k.sha1().equals(f.sha1()))) continue;
                ClientModIntegrity.Verdict v = judge.apply(
                    new ClientModIntegrity.Report(true, Map.of(), List.of(f)));
                if (!v.unverified().isEmpty()) {
                    outFiles.add(new File(f.fileName(), f.sha1(),
                        f.carrierSha1() == null ? "" : f.carrierSha1(), f.modIds()));
                }
            }
        }
        if (outMods.size() == mods.size() && outFiles.size() == files.size()) return this;
        return new ModCheckLatch(outMods, outFiles);
    }
}
