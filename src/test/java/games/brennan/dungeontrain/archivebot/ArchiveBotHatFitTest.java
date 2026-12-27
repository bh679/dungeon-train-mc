package games.brennan.dungeontrain.archivebot;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every hat in {@code archive_bot/hats.json} fits the bot: no face shares a plane with a head face or
 * another of its own faces (the skin draws without culling, so even opposite-facing coplanar faces
 * z-fight), perched hats stay clear of the lamp shade, and no two boxes share texels.
 */
class ArchiveBotHatFitTest {

    /** Head boxes in head-local px, as in {@code ArchiveBotModel#createBodyLayer}. The last two are the lamp. */
    private static final double[][] HEAD = {
        {-4.0, -7.0, -3.98, 4.0, 0.0, 0.98},
        {-4.5, -6.5, -4.0, 4.5, -0.5, 1.0},
        {-3.5, -6.0, -5.0, 3.5, -2.0, -4.0},
        {-3.5, -8.0, -2.5, 3.5, -7.0, 0.5},
        {-4.0, -6.5, 1.0, 4.0, -0.5, 2.0},
        {-3.5, -5.5, 2.0, 3.5, -1.5, 3.0},
        {-2.5, -4.5, 3.0, 2.5, -2.5, 4.0},
        {2.48, -9.0, -1.0, 3.48, -7.0, 0.0},
        {0.5, -9.5, -3.0, 3.5, -8.5, -1.0},
    };
    private static final int LAMP_FIRST = 7;
    private static final double[] SHADE = HEAD[8];
    private static final double EPS = 0.005;
    private static final double MIN_SHADE_GAP = 0.1;
    private static final int TEXTURE = 128;

    private record HatBox(String hat, int index, double[] local, double[] head, boolean tilted, int[] uv) {}

    private static List<HatBox> boxes() throws IOException {
        JsonObject json = JsonParser.parseString(
                Files.readString(RepoPaths.resources().resolve("assets/dungeontrain/archive_bot/hats.json"))).getAsJsonObject();
        JsonArray pivot = json.getAsJsonArray("pivot");
        double tilt = json.get("tilt").getAsDouble();
        List<HatBox> out = new ArrayList<>();
        for (String id : json.getAsJsonObject("hats").keySet()) {
            JsonObject hat = json.getAsJsonObject("hats").getAsJsonObject(id);
            boolean full = hat.get("full").getAsBoolean();
            double t = full ? 0 : tilt;
            double[] p = full ? new double[3] : new double[]{pivot.get(0).getAsDouble(), pivot.get(1).getAsDouble(), pivot.get(2).getAsDouble()};
            int i = 0;
            for (JsonElement e : hat.getAsJsonArray("boxes")) {
                JsonObject o = e.getAsJsonObject();
                double[] b = new double[6];
                for (int k = 0; k < 6; k++) b[k] = o.getAsJsonArray("box").get(k).getAsDouble();
                out.add(new HatBox(id, i++, b, toHead(b, p, t), t != 0,
                        new int[]{o.getAsJsonArray("uv").get(0).getAsInt(), o.getAsJsonArray("uv").get(1).getAsInt()}));
            }
        }
        return out;
    }

    /** The box's head-local bounds after the hat's zRot tilt and pivot (an AABB when tilted). */
    private static double[] toHead(double[] b, double[] p, double t) {
        double c = Math.cos(t), s = Math.sin(t);
        double x0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y0 = Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
        for (double x : new double[]{b[0], b[3]}) {
            for (double y : new double[]{b[1], b[4]}) {
                double rx = x * c - y * s + p[0], ry = x * s + y * c + p[1];
                x0 = Math.min(x0, rx); x1 = Math.max(x1, rx); y0 = Math.min(y0, ry); y1 = Math.max(y1, ry);
            }
        }
        return new double[]{x0, y0, b[2] + p[2], x1, y1, b[5] + p[2]};
    }

    private static void coplanar(double[] a, double[] b, int[] axes, String what, List<String> issues) {
        for (int ax : axes) {
            int o1 = (ax + 1) % 3, o2 = (ax + 2) % 3;
            double ov1 = Math.min(a[o1 + 3], b[o1 + 3]) - Math.max(a[o1], b[o1]);
            double ov2 = Math.min(a[o2 + 3], b[o2 + 3]) - Math.max(a[o2], b[o2]);
            if (ov1 <= 0.001 || ov2 <= 0.001) continue;
            for (double fa : new double[]{a[ax], a[ax + 3]}) {
                for (double fb : new double[]{b[ax], b[ax + 3]}) {
                    if (Math.abs(fa - fb) < EPS) issues.add(what + " share the plane " + "xyz".charAt(ax) + "=" + fa);
                }
            }
        }
    }

    @Test
    void noFaceSharesAPlane() throws IOException {
        List<HatBox> all = boxes();
        List<String> issues = new ArrayList<>();
        for (HatBox a : all) {
            for (HatBox b : all) {
                if (a.hat().equals(b.hat()) && b.index() > a.index()) {
                    coplanar(a.local(), b.local(), new int[]{0, 1, 2}, a.hat() + " boxes " + a.index() + "/" + b.index(), issues);
                }
            }
            boolean full = !a.tilted() && ArchiveBotHat.byId(a.hat()).coversLamp();
            int headBoxes = full ? LAMP_FIRST : HEAD.length; // a full-head hat hides the lamp
            for (int k = 0; k < headBoxes; k++) {
                // A tilted box only keeps its z faces axis-aligned.
                coplanar(a.head(), HEAD[k], a.tilted() ? new int[]{2} : new int[]{0, 1, 2},
                        a.hat() + " box " + a.index() + " and head box " + k, issues);
            }
        }
        assertTrue(issues.isEmpty(), String.join("\n", issues));
    }

    @Test
    void perchedHatsClearTheLampShade() throws IOException {
        for (HatBox a : boxes()) {
            if (ArchiveBotHat.byId(a.hat()).coversLamp()) continue;
            double gap = -Double.MAX_VALUE;
            for (int ax = 0; ax < 3; ax++) {
                gap = Math.max(gap, Math.max(SHADE[ax] - a.head()[ax + 3], a.head()[ax] - SHADE[ax + 3]));
            }
            assertTrue(gap >= MIN_SHADE_GAP, a.hat() + " box " + a.index() + " is " + gap + " px from the lamp shade");
        }
    }

    @Test
    void hatsJsonMatchesTheEnum() throws IOException {
        List<String> ids = boxes().stream().map(HatBox::hat).distinct().toList();
        for (ArchiveBotHat hat : ArchiveBotHat.values()) {
            if (hat != ArchiveBotHat.NONE) assertTrue(ids.contains(hat.id()), hat.id() + " has no shape");
        }
        assertEquals(ArchiveBotHat.values().length - 1, ids.size());
    }

    @Test
    void uvFootprintsDoNotOverlap() throws IOException {
        List<int[]> rects = new ArrayList<>();
        for (HatBox a : boxes()) {
            int w = texel(a.local()[3] - a.local()[0]), h = texel(a.local()[4] - a.local()[1]), d = texel(a.local()[5] - a.local()[2]);
            int[] r = {a.uv()[0], a.uv()[1], a.uv()[0] + 2 * (d + w), a.uv()[1] + d + h};
            assertTrue(r[2] <= TEXTURE && r[3] <= TEXTURE, a.hat() + " box " + a.index() + " runs off the atlas");
            for (int[] o : rects) {
                boolean overlap = r[0] < o[2] && o[0] < r[2] && r[1] < o[3] && o[1] < r[3];
                assertTrue(!overlap, a.hat() + " box " + a.index() + " overlaps another box's texels");
            }
            rects.add(r);
        }
    }

    private static int texel(double size) {
        return Math.max(1, (int) Math.round(size));
    }
}
