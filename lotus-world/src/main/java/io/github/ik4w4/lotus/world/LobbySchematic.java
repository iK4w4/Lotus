package io.github.ik4w4.lotus.world;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure JSON schematic/backup format (no Bukkit, no Gson dependency):
 *
 * {
 *   "format": "lotus-lobby-schematic", "version": 1,
 *   "name": "my-lobby", "world": "world",
 *   "size": {"x": 33, "y": 6, "z": 33},
 *   "origin": {"x": 16, "y": 6, "z": 16},
 *   "includeAir": false,
 *   "blocks": [{"x":0,"y":0,"z":0,"material":"STONE","data":"minecraft:stone"}]
 * }
 *
 * Block coords are relative to the region's min corner. "origin" is
 * the spawn block's offset inside the region, so import aligns the
 * schematic's spawn with the target spawn. "data" is the full
 * BlockData string (orientation etc.); material alone is the fallback.
 * Backups use the same format with includeAir=true so undo restores
 * air exactly. Parsing is strict: malformed JSON, wrong format,
 * out-of-bounds blocks or too many blocks are rejected whole, never
 * partially applied.
 */
public final class LobbySchematic {
    private LobbySchematic() { }

    public static final String FORMAT = "lotus-lobby-schematic";
    public static final int VERSION = 1;

    public static final class BlockEntry {
        public final int x, y, z;
        public final String material;
        public final String data; // may be null
        public BlockEntry(int x, int y, int z, String material, String data) {
            this.x = x; this.y = y; this.z = z;
            this.material = material; this.data = data;
        }
    }

    public static final class Schematic {
        public String name = "";
        public String world = "";
        public int sizeX, sizeY, sizeZ;
        public int originX, originY, originZ;
        /** Absolute min corner (backups only; import ignores it and
         *  aligns "origin" with the target spawn instead). */
        public int minX, minY, minZ;
        public boolean hasMin;
        public boolean includeAir;
        public final List<BlockEntry> blocks = new ArrayList<BlockEntry>();

        public long volume() {
            return (long) sizeX * sizeY * sizeZ;
        }
    }

    public static final class ParseException extends Exception {
        public ParseException(String message) { super(message); }
    }

    // ---- writing ----

    private static String esc(String s) {
        StringBuilder out = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.toString();
    }

    public static String toJson(Schematic s) {
        StringBuilder out = new StringBuilder();
        out.append("{\n");
        out.append("  \"format\": \"").append(FORMAT).append("\",\n");
        out.append("  \"version\": ").append(VERSION).append(",\n");
        out.append("  \"name\": \"").append(esc(s.name)).append("\",\n");
        out.append("  \"world\": \"").append(esc(s.world)).append("\",\n");
        out.append("  \"size\": {\"x\": ").append(s.sizeX)
           .append(", \"y\": ").append(s.sizeY)
           .append(", \"z\": ").append(s.sizeZ).append("},\n");
        out.append("  \"origin\": {\"x\": ").append(s.originX)
           .append(", \"y\": ").append(s.originY)
           .append(", \"z\": ").append(s.originZ).append("},\n");
        if (s.hasMin) {
            out.append("  \"min\": {\"x\": ").append(s.minX)
               .append(", \"y\": ").append(s.minY)
               .append(", \"z\": ").append(s.minZ).append("},\n");
        }
        out.append("  \"includeAir\": ").append(s.includeAir).append(",\n");
        out.append("  \"blocks\": [");
        for (int i = 0; i < s.blocks.size(); i++) {
            BlockEntry b = s.blocks.get(i);
            if (i > 0) out.append(',');
            out.append("\n    {\"x\": ").append(b.x)
               .append(", \"y\": ").append(b.y)
               .append(", \"z\": ").append(b.z)
               .append(", \"material\": \"").append(esc(b.material))
               .append('"');
            if (b.data != null && !b.data.isEmpty()) {
                out.append(", \"data\": \"").append(esc(b.data)).append('"');
            }
            out.append('}');
        }
        if (!s.blocks.isEmpty()) out.append('\n').append("  ");
        out.append("]\n}\n");
        return out.toString();
    }

    // ---- reading ----

    public static Schematic fromJson(String json, int maxBlocks)
            throws ParseException {
        if (json == null) throw new ParseException("empty file");
        Object root = new Parser(json).parse();
        if (!(root instanceof Map)) {
            throw new ParseException("root is not an object");
        }
        Map<?, ?> map = (Map<?, ?>) root;
        if (!FORMAT.equals(map.get("format"))) {
            throw new ParseException("not a " + FORMAT + " file");
        }
        int version = intField(map, "version", -1);
        if (version != VERSION) {
            throw new ParseException("unsupported version " + version);
        }
        Schematic s = new Schematic();
        s.name = stringField(map, "name", "");
        s.world = stringField(map, "world", "");
        Map<?, ?> size = objectField(map, "size");
        s.sizeX = intField(size, "x", -1);
        s.sizeY = intField(size, "y", -1);
        s.sizeZ = intField(size, "z", -1);
        if (s.sizeX < 1 || s.sizeY < 1 || s.sizeZ < 1
                || s.sizeX > 512 || s.sizeY > 512 || s.sizeZ > 512) {
            throw new ParseException("bad size " + s.sizeX + "x"
                    + s.sizeY + "x" + s.sizeZ);
        }
        Map<?, ?> origin = objectField(map, "origin");
        s.originX = intField(origin, "x", 0);
        s.originY = intField(origin, "y", 0);
        s.originZ = intField(origin, "z", 0);
        if (map.get("min") != null) {
            Map<?, ?> min = objectField(map, "min");
            s.minX = intField(min, "x", 0);
            s.minY = intField(min, "y", 0);
            s.minZ = intField(min, "z", 0);
            s.hasMin = true;
        }
        Object air = map.get("includeAir");
        s.includeAir = air instanceof Boolean
                && ((Boolean) air).booleanValue();
        Object blocks = map.get("blocks");
        if (!(blocks instanceof List)) {
            throw new ParseException("blocks is not a list");
        }
        List<?> list = (List<?>) blocks;
        if (list.size() > Math.max(0, maxBlocks)) {
            throw new ParseException(list.size() + " blocks, limit is "
                    + maxBlocks);
        }
        for (Object item : list) {
            if (!(item instanceof Map)) {
                throw new ParseException("block entry is not an object");
            }
            Map<?, ?> b = (Map<?, ?>) item;
            int x = intField(b, "x", Integer.MIN_VALUE);
            int y = intField(b, "y", Integer.MIN_VALUE);
            int z = intField(b, "z", Integer.MIN_VALUE);
            String material = stringField(b, "material", "");
            String data = stringField(b, "data", null);
            if (x < 0 || y < 0 || z < 0 || x >= s.sizeX
                    || y >= s.sizeY || z >= s.sizeZ) {
                throw new ParseException("block out of bounds: "
                        + x + "," + y + "," + z);
            }
            if (!material.matches("[A-Z0-9_]+")) {
                throw new ParseException("bad material '" + material + "'");
            }
            s.blocks.add(new BlockEntry(x, y, z, material, data));
        }
        return s;
    }

    /**
     * Legacy mod text format (pre-unify Fabric/NeoForge export and
     * backup): optional dimension line or "# lotus lobby schematic
     * v1" header, then "dx dy dz block_id" lines relative to the
     * lobby spawn. Read-only migration path: old .txt files still
     * import/restore on every platform; new writes are JSON v1.
     * Strict like fromJson: a malformed line rejects the file.
     */
    public static Schematic fromLegacyText(String text, int maxBlocks)
            throws ParseException {
        if (text == null) throw new ParseException("empty file");
        Schematic s = new Schematic();
        List<int[]> coords = new ArrayList<int[]>();
        List<String> ids = new ArrayList<String>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] a = line.split("\\s+");
            if (a.length == 1 && coords.isEmpty()) {
                s.world = a[0]; // snapshot dimension line
                continue;
            }
            if (a.length != 4) {
                throw new ParseException("bad legacy line '" + line + "'");
            }
            int x, y, z;
            try {
                x = Integer.parseInt(a[0]);
                y = Integer.parseInt(a[1]);
                z = Integer.parseInt(a[2]);
            } catch (NumberFormatException e) {
                throw new ParseException("bad legacy coords '" + line + "'");
            }
            String id = a[3].toLowerCase(java.util.Locale.ROOT);
            if (!id.matches("[a-z0-9_]+(:[a-z0-9_/]+)?")) {
                throw new ParseException("bad legacy block '" + a[3] + "'");
            }
            coords.add(new int[]{x, y, z});
            ids.add(id);
            if (coords.size() > Math.max(0, maxBlocks)) {
                throw new ParseException(coords.size()
                        + " blocks, limit is " + maxBlocks);
            }
            minX = Math.min(minX, x); maxX = Math.max(maxX, x);
            minY = Math.min(minY, y); maxY = Math.max(maxY, y);
            minZ = Math.min(minZ, z); maxZ = Math.max(maxZ, z);
        }
        if (coords.isEmpty()) throw new ParseException("no blocks");
        s.sizeX = maxX - minX + 1;
        s.sizeY = maxY - minY + 1;
        s.sizeZ = maxZ - minZ + 1;
        if (s.sizeX > 512 || s.sizeY > 512 || s.sizeZ > 512) {
            throw new ParseException("bad size " + s.sizeX + "x"
                    + s.sizeY + "x" + s.sizeZ);
        }
        // Legacy coords are spawn-relative: spawn is the origin.
        s.originX = -minX; s.originY = -minY; s.originZ = -minZ;
        for (int i = 0; i < coords.size(); i++) {
            String id = ids.get(i);
            String path = id.contains(":")
                    ? id.substring(id.indexOf(':') + 1) : id;
            if (path.equals("air") || path.equals("cave_air")
                    || path.equals("void_air")) s.includeAir = true;
            int[] c = coords.get(i);
            s.blocks.add(new BlockEntry(c[0] - minX, c[1] - minY,
                    c[2] - minZ,
                    path.toUpperCase(java.util.Locale.ROOT),
                    id.contains(":") ? id : "minecraft:" + id));
        }
        return s;
    }

    /** JSON v1 or legacy mod text, by content. */
    public static Schematic fromAny(String text, int maxBlocks)
            throws ParseException {
        if (text == null) throw new ParseException("empty file");
        return text.trim().startsWith("{")
                ? fromJson(text, maxBlocks)
                : fromLegacyText(text, maxBlocks);
    }

    private static Map<?, ?> objectField(Map<?, ?> map, String key)
            throws ParseException {
        Object v = map.get(key);
        if (v == null) return new LinkedHashMap<Object, Object>();
        if (!(v instanceof Map)) {
            throw new ParseException(key + " is not an object");
        }
        return (Map<?, ?>) v;
    }

    private static int intField(Map<?, ?> map, String key, int fallback)
            throws ParseException {
        Object v = map.get(key);
        if (v == null) return fallback;
        if (!(v instanceof Number)) {
            throw new ParseException(key + " is not a number");
        }
        double d = ((Number) v).doubleValue();
        if (d != Math.floor(d) || d < Integer.MIN_VALUE
                || d > Integer.MAX_VALUE) {
            throw new ParseException(key + " is not a whole number");
        }
        return (int) d;
    }

    private static String stringField(Map<?, ?> map, String key,
                                      String fallback) throws ParseException {
        Object v = map.get(key);
        if (v == null) return fallback;
        if (!(v instanceof String)) {
            throw new ParseException(key + " is not a string");
        }
        return (String) v;
    }

    /** Minimal strict JSON parser: objects, arrays, strings, numbers,
     *  booleans, null. Trailing content is an error. */
    private static final class Parser {
        private final String text;
        private int pos;

        Parser(String text) { this.text = text; }

        Object parse() throws ParseException {
            Object value = value();
            skipWhitespace();
            if (pos != text.length()) {
                throw new ParseException("trailing content at " + pos);
            }
            return value;
        }

        private void skipWhitespace() {
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }

        private char peek() throws ParseException {
            skipWhitespace();
            if (pos >= text.length()) {
                throw new ParseException("unexpected end of file");
            }
            return text.charAt(pos);
        }

        private Object value() throws ParseException {
            char c = peek();
            if (c == '{') return object();
            if (c == '[') return array();
            if (c == '"') return string();
            if (c == 't') { literal("true"); return Boolean.TRUE; }
            if (c == 'f') { literal("false"); return Boolean.FALSE; }
            if (c == 'n') { literal("null"); return null; }
            return number();
        }

        private void literal(String word) throws ParseException {
            if (!text.regionMatches(pos, word, 0, word.length())) {
                throw new ParseException("bad literal at " + pos);
            }
            pos += word.length();
        }

        private Map<String, Object> object() throws ParseException {
            Map<String, Object> map = new LinkedHashMap<String, Object>();
            pos++; // {
            if (peek() == '}') { pos++; return map; }
            while (true) {
                if (peek() != '"') {
                    throw new ParseException("object key must be a string");
                }
                String key = string();
                if (peek() != ':') {
                    throw new ParseException("expected ':' at " + pos);
                }
                pos++;
                map.put(key, value());
                char next = peek();
                if (next == ',') { pos++; continue; }
                if (next == '}') { pos++; return map; }
                throw new ParseException("expected ',' or '}' at " + pos);
            }
        }

        private List<Object> array() throws ParseException {
            List<Object> list = new ArrayList<Object>();
            pos++; // [
            if (peek() == ']') { pos++; return list; }
            while (true) {
                list.add(value());
                char next = peek();
                if (next == ',') { pos++; continue; }
                if (next == ']') { pos++; return list; }
                throw new ParseException("expected ',' or ']' at " + pos);
            }
        }

        private String string() throws ParseException {
            StringBuilder out = new StringBuilder();
            pos++; // opening quote
            while (pos < text.length()) {
                char c = text.charAt(pos++);
                if (c == '"') return out.toString();
                if (c == '\\') {
                    if (pos >= text.length()) break;
                    char e = text.charAt(pos++);
                    switch (e) {
                        case '"': out.append('"'); break;
                        case '\\': out.append('\\'); break;
                        case '/': out.append('/'); break;
                        case 'b': out.append('\b'); break;
                        case 'f': out.append('\f'); break;
                        case 'n': out.append('\n'); break;
                        case 'r': out.append('\r'); break;
                        case 't': out.append('\t'); break;
                        case 'u':
                            if (pos + 4 > text.length()) {
                                throw new ParseException("bad \\u escape");
                            }
                            try {
                                out.append((char) Integer.parseInt(
                                        text.substring(pos, pos + 4), 16));
                            } catch (NumberFormatException ex) {
                                throw new ParseException("bad \\u escape");
                            }
                            pos += 4;
                            break;
                        default:
                            throw new ParseException(
                                    "bad escape \\" + e);
                    }
                } else {
                    out.append(c);
                }
            }
            throw new ParseException("unterminated string");
        }

        private Number number() throws ParseException {
            int start = pos;
            if (pos < text.length() && text.charAt(pos) == '-') pos++;
            boolean any = false;
            while (pos < text.length()) {
                char c = text.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '.' || c == 'e'
                        || c == 'E' || c == '+' || c == '-') {
                    pos++; any = true;
                } else break;
            }
            if (!any) throw new ParseException("bad value at " + pos);
            try {
                return Double.valueOf(text.substring(start, pos));
            } catch (NumberFormatException e) {
                throw new ParseException("bad number at " + start);
            }
        }
    }
}
