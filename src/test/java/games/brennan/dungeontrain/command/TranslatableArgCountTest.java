package games.brennan.dungeontrain.command;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.Test;

import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Every {@code Component.translatable("key", args...)} must pass at least as many args as the
 * English text has placeholders. With too few, the game gives up on the text and shows it raw:
 * deleting a whole room printed {@code Editor: deleted '%s' template%s}.
 *
 * <p>Parse only, so it is quick. Calls whose key is not a plain string are out of reach.</p>
 */
class TranslatableArgCountTest {

    private static final String CALL = "Component.translatable(";
    private static final String EN_US = "src/main/resources/assets/dungeontrain/lang/en_us.json";
    private static final Pattern PLACEHOLDER = Pattern.compile("%(?:(\\d+)\\$)?([A-Za-z%])");

    @Test
    void everyMessageGetsAsManyValuesAsItsTextNeeds() throws IOException {
        JsonObject texts = JsonParser.parseString(Files.readString(RepoPaths.root().resolve(EN_US))).getAsJsonObject();
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) fail("no system Java compiler: the test JVM must be a full JDK");

        List<String> offenders = new ArrayList<>();
        int[] checked = {0};
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(null, null, null)) {
            JavacTask task = (JavacTask) compiler.getTask(null, fm, diagnostic -> { }, List.of("-proc:none"), null,
                fm.getJavaFileObjectsFromPaths(sourcesWithCalls()));
            Trees trees = Trees.instance(task);
            for (CompilationUnitTree cu : task.parse()) scan(cu, trees, texts, offenders, checked);
        }

        assertTrue(checked[0] > 500, "found suspiciously few translatable calls: " + checked[0]);
        assertTrue(offenders.isEmpty(), "messages given fewer values than their text needs:\n  "
            + String.join("\n  ", offenders));
    }

    @Test
    void countsPlainAndNumberedPlaceholders() {
        assertEquals(0, placeholders("100%% done"));
        assertEquals(2, placeholders("deleted '%s' template%s"));
        assertEquals(3, placeholders("%3$s before %1$s"));
    }

    private static void scan(CompilationUnitTree cu, Trees trees, JsonObject texts, List<String> offenders, int[] checked) {
        new TreeScanner<Void, Void>() {
            @Override
            public Void visitMethodInvocation(MethodInvocationTree call, Void unused) {
                String key = literalKey(call);
                if (key != null && texts.has(key)) {
                    checked[0]++;
                    int given = call.getArguments().size() - 1;
                    int needed = placeholders(texts.get(key).getAsString());
                    if (given < needed) {
                        long line = cu.getLineMap().getLineNumber(trees.getSourcePositions().getStartPosition(cu, call));
                        String file = cu.getSourceFile().getName();
                        offenders.add(file.substring(file.lastIndexOf('/') + 1) + ":" + line + "  " + key
                            + " gets " + given + ", needs " + needed);
                    }
                }
                return super.visitMethodInvocation(call, unused);
            }
        }.scan(cu, null);
    }

    /** The key of a {@code Component.translatable("key", ...)} call, or null for any other call. */
    private static String literalKey(MethodInvocationTree call) {
        if (!(call.getMethodSelect() instanceof MemberSelectTree select)) return null;
        if (!select.getIdentifier().contentEquals("translatable")) return null;
        if (!select.getExpression().toString().endsWith("Component")) return null;
        List<? extends ExpressionTree> args = call.getArguments();
        return !args.isEmpty() && args.get(0) instanceof LiteralTree literal
            && literal.getValue() instanceof String key ? key : null;
    }

    private static int placeholders(String text) {
        int plain = 0;
        int highest = 0;
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            if (m.group(2).equals("%")) continue;
            if (m.group(1) == null) plain++;
            else highest = Math.max(highest, Integer.parseInt(m.group(1)));
        }
        return Math.max(plain, highest);
    }

    private static List<Path> sourcesWithCalls() throws IOException {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(RepoPaths.root().resolve("src/main/java"))) {
            for (Path p : (Iterable<Path>) walk.filter(p -> p.toString().endsWith(".java"))::iterator) {
                if (Files.readString(p).contains(CALL)) out.add(p);
            }
        }
        return out;
    }
}
