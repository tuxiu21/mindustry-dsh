import arc.Core;
import arc.Events;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.net.NetConnection;
import mindustry.server.RewindServer;
import java.nio.file.*;
import static mindustry.Vars.*;

// Use the real server with a disposable data directory. No test code enters either image.
public final class TimeControlTest {
    private static Player client;
    private static String reply;

    private static String call(String command) {
        reply = null;
        netServer.clientCommands.handleMessage(command, client);
        if (reply == null) throw new AssertionError("No reply for " + command);
        return reply;
    }

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("Unexpected state, last command returned " + reply);
    }

    private static void run(boolean restart) throws Exception {
        check(net.server() && state.isPaused() && state.rules.attackMode);
        check(!state.isCampaign() && state.rules.defaultTeam.core() != null && state.rules.waveTeam.core() != null);
        client = Player.create();
        client.con = new NetConnection("127.0.0.1") {
            public void close() {}
            public void send(Object packet, boolean reliable) {
                if (packet instanceof SendMessageCallPacket2 msg) reply = msg.message;
            }
        };
        if (restart) {
            check((long)state.tick == 425 && call("/status").contains("paused"));
            return;
        }
        check(state.tick == 0 && call("/status").contains("Fungal Pass"));
        check(call("/resume").contains("running") && state.isPlaying());
        state.tick = 425;
        check(call("/pause").contains("paused"));
        String id = call("/save").split(" ")[1];
        check(call("/saves").contains(id));
        state.tick = 910;
        check(call("/load ../HEAD").contains("Unknown") && state.tick == 910);
        check(call("/load " + id).contains("paused") && (long)state.tick == 425);
        check(call("/reset").contains("paused") && state.tick == 0);

        // No connected player in this disposable world. Disconnect must pause and save.
        call("/resume");
        state.tick = 300;
        Events.fire(Trigger.update);
        check(state.isPaused() && call("/status").contains("checkpoint=a"));
        String auto = Files.readString(Path.of("timeline/HEAD")).trim();
        call("/reset");
        check(call("/load " + auto).contains("tick=300"));

        // Remove cores in this test process and let the engine decide both outcomes.
        for (var core : state.rules.defaultTeam.cores().copy()) core.tile.remove();
        logic.update();
        check(state.gameOver);
        check(call("/resume").contains("defeat") && state.isPaused());
        check(call("/load " + id).contains("paused"));
        for (var core : state.rules.waveTeam.cores().copy()) core.tile.remove();
        logic.update();
        check(state.gameOver);
        check(call("/status").contains("victory") && state.isPaused());
        check(Files.readAllLines(Path.of("timeline/results.log")).size() == 2);
        check(call("/load " + id).contains("paused"));
    }

    public static void main(String[] args) {
        Events.on(ServerLoadEvent.class, event -> Core.app.post(() -> Core.app.post(() -> {
            try {
                run(args.length != 0);
                System.out.println("PASS " + (args.length == 0 ? "clock, save, reset and results" : "restart"));
                System.exit(0);
            } catch (Throwable t) {
                t.printStackTrace();
                System.exit(1);
            }
        })));
        RewindServer.main(new String[0]);
    }
}
