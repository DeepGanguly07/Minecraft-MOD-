import com.sun.net.httpserver.HttpServer;
import dev.architectvillager.core.*;
import java.net.InetSocketAddress;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.Executors;

public class CoreTest {
    static int n;
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); n++; }

    public static void main(String[] args) throws Exception {
        Substitutions s = new Substitutions(true, List.of());
        check(s.apply("diamond_block").equals("minecraft:light_blue_concrete"), "diamond");
        check(s.apply("minecraft:GOLD_BLOCK").equals("minecraft:yellow_terracotta"), "gold");
        for (String id : new String[]{"netherite_block","ancient_debris","emerald_block","beacon","enchanting_table",
                "red_shulker_box","spawner","deepslate_diamond_ore","bedrock","lava","mod:ruby_block"})
            check(!s.apply(id).equals("minecraft:" + id), id);
        check(s.apply("oak_stairs[facing=east]").equals("minecraft:oak_stairs[facing=east]"), "state kept");
        check(new Substitutions(false, List.of()).apply("diamond_block").endsWith("diamond_block"), "toggle off");
        check(new Substitutions(false, List.of()).apply("bedrock").endsWith("stone_bricks"), "bedrock always");

        for (String p : new String[]{"build a cozy 2-story oak cottage with a glass roof", "a stone tower",
                "make a big 3 floor birch house", "tiny hut", "build a 15x15 three story diamond house"}) {
            Blueprint b = Blueprint.parse(LocalDesigner.respond(p).blueprint(), 32, 4000);
            check(b.voxels().size() > 40 && b.sizeY() <= 32, p + " " + b.voxels().size());
            System.out.println(p + " -> " + b.sizeX() + "x" + b.sizeY() + "x" + b.sizeZ() + ", " + b.voxels().size());
        }
        check(LocalDesigner.respond("hello").blueprint() == null, "chat");
        for (String bad : new String[]{"{}", "{\"ops\":[]}", "{\"ops\":[{\"from\":[0,0,0],\"to\":[99,99,99],\"block\":\"stone\"}]}",
                "{\"ops\":[{\"from\":[0,0],\"block\":\"stone\"}]}"}) {
            boolean threw = false;
            try { Blueprint.parse(com.google.gson.JsonParser.parseString(bad).getAsJsonObject(), 32, 4000); }
            catch (IllegalArgumentException e) { threw = true; }
            check(threw, "reject " + bad);
        }
        Path f = Files.createTempDirectory("c").resolve("a.json");
        ModConfig.load(f);
        Files.writeString(f, "{\"blocksPerTick\":99,\"apiKey\":null}");
        check(ModConfig.load(f).blocksPerTick == 3, "clamp");

        // Mock server speaking all three provider formats.
        String inner = "{\\\"reply\\\":\\\"ok\\\",\\\"blueprint\\\":null}";
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        srv.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String body = path.endsWith("generateContent") ? "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + inner + "\"}]}}]}"
                    : path.equals("/api/chat") ? "{\"message\":{\"content\":\"" + inner + "\"}}"
                    : "{\"choices\":[{\"message\":{\"content\":\"" + inner + "\"}}]}";
            ex.getRequestBody().readAllBytes();
            ex.sendResponseHeaders(200, body.length());
            ex.getResponseBody().write(body.getBytes());
            ex.close();
        });
        srv.start();
        var pool = Executors.newFixedThreadPool(2);
        for (String provider : new String[]{"gemini", "openai", "ollama"}) {
            ModConfig c = new ModConfig();
            c.provider = provider; c.apiKey = "k"; c.baseUrl = "http://127.0.0.1:" + srv.getAddress().getPort();
            AiReply r = new AiClient(c, pool).ask(List.of(new AiClient.Turn(true, "hi")), new byte[]{1, 2}).get();
            check(r.reply().equals("ok") && r.blueprint() == null, provider);
        }
        srv.stop(0); pool.shutdown();
        System.out.println("PASSED " + n + " checks");
    }
}
