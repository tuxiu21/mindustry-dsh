package mindustry.server;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.util.Log;
import mindustry.core.GameState.State;
import mindustry.game.EventType.*;
import mindustry.game.Gamemode;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.io.SaveIO;
import mindustry.maps.Map;
import mindustry.net.Administration.Config;
import mindustry.net.WorldReloader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import static mindustry.Vars.*;
import static java.nio.file.StandardCopyOption.*;

/** A separate server entry point. No changes to the vanilla packets or client. */
public final class RewindServer {
    private static final Path store = Path.of("timeline");
    private static final Path head = store.resolve("HEAD");
    private static final String autoId = "a[0-9]{13,16}", manualId = "s[0-9]{13,16}";
    private static final double interval = 60 * 60; // simulation ticks
    private Map level;
    private double lastSave;
    private long sequence;
    private String outcome = "playing";
    private String current;

    public static void main(String[] args) {
        Events.on(ServerLoadEvent.class, e -> Core.app.post(() -> new RewindServer().start()));
        ServerLauncher.main(new String[0]);
    }

    private void start() {
        level = maps.customMaps().find(m -> m.file.name().equals("fungalPass.msav"));
        if (level == null) throw new IllegalStateException("Missing fungalPass.msav");
        Config.autoPause.set(false); // a join must never release a manual pause
        Config.autosave.set(false);
        Config.strict.set(true);
        Config.allowCustomClients.set(false);
        Config.enableVotekick.set(false);
        netServer.admins.setPlayerLimit(1);
        ServerControl.instance.lastMode = Gamemode.attack;
        ServerControl.instance.gameOverListener = event -> {
            if (ended()) return;
            outcome = event.winner == state.rules.defaultTeam ? "victory" : "defeat";
            state.set(State.paused);
            String line = Instant.now() + " " + outcome + " winner=" + event.winner.name
                + " wave=" + state.wave + " tick=" + (long)state.tick + " checkpoint=" + current;
            Log.info("RESULT " + line);
            try {
                Files.writeString(store.resolve("results.log"), line + "\n",
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException err) { Log.err(err); }
            Groups.player.each(this::welcome);
        };
        try {
            Files.createDirectories(store);
            if (Files.exists(head)) restore(Files.readString(head).trim());
            else resetWorld();
        } catch (IOException err) { throw new UncheckedIOException(err); }

        register();
        Events.on(PlayerJoin.class, e -> welcome(e.player));
        Events.run(Trigger.update, () -> {
            if (!state.isPlaying() || ended()) return;
            if (Groups.player.isEmpty()) state.set(State.paused);
            if (state.isPaused() || state.tick - lastSave >= interval) {
                lastSave = state.tick;
                try { save(false); } catch (IOException | RuntimeException err) { Log.err(err); }
            }
        });
        netServer.openServer();
        if (!net.server()) throw new IllegalStateException("Could not bind game port");
        Log.info("READY " + status());
    }

    private boolean ended() { return !outcome.equals("playing"); }

    private String status() {
        return level.plainName() + " attack " + (ended() ? outcome : state.isPaused() ? "paused" : "running")
            + " wave=" + state.wave + " tick=" + (long)state.tick + " checkpoint=" + current;
    }

    private void welcome(Player p) {
        p.sendMessage(status() + "\n/pause /resume /save /saves /load <id> /reset /status");
    }

    @FunctionalInterface
    interface Action { String run(String[] args) throws IOException; }

    private void command(String name, String usage, String help, Action action) {
        netServer.clientCommands.<Player>register(name, usage, help, (args, player) -> {
            try {
                String result = action.run(args);
                player.sendMessage(result);
                Log.info("CONTROL /" + name + " " + status());
            } catch (IOException | RuntimeException err) {
                Log.err(err);
                player.sendMessage("Command failed. Check /status and /saves.");
            }
        });
    }

    private void register() {
        command("status", "", "Game clock and result.", a -> status());
        command("pause", "", "Pause the game clock.", a -> {
            state.set(State.paused);
            return status();
        });
        command("resume", "", "Continue the game clock.", a -> {
            if (!ended()) state.set(State.playing);
            return status();
        });
        command("save", "", "Create a manual checkpoint.", a ->
            ended() ? status() : "Saved " + save(true));
        command("saves", "", "List manual and automatic checkpoints, newest first.", a ->
            "Manual " + String.join(" ", ids(manualId)) + "\nAuto " + String.join(" ", ids(autoId)));
        command("load", "<id>", "Return to a checkpoint, paused.", a -> {
            if (!exists(a[0])) return "Unknown checkpoint. Use /saves.";
            restore(a[0]);
            return status();
        });
        command("reset", "", "Start the same map again, paused.", a -> {
            resetWorld();
            return status();
        });
    }
private List<String> ids(String pattern) throws IOException {
        try (var paths = Files.list(store)) {
            return paths.map(p -> p.getFileName().toString())
                .filter(f -> f.endsWith(".msav")).map(f -> f.substring(0, f.length() - 5))
                .filter(id -> id.matches(pattern)).sorted(Comparator.reverseOrder()).toList();
        }
    }

    private boolean exists(String id) {
        return (id.matches(autoId) || id.matches(manualId)) && Files.isRegularFile(file(id));
    }

    private Path file(String id) { return store.resolve(id + ".msav"); }

    private void pointTo(String id) throws IOException {
        var tmp = store.resolve("HEAD.part");
        Files.writeString(tmp, id + "\n");
        Files.move(tmp, head, REPLACE_EXISTING, ATOMIC_MOVE);
        current = id;
        lastSave = state.tick;
    }

    private String save(boolean manual) throws IOException {
        String id;
        do {
            sequence = Math.max(sequence + 1, System.currentTimeMillis());
            id = (manual ? "s" : "a") + sequence;
        } while (exists(id));
        var tmp = store.resolve("pending.msav");
        SaveIO.write(new Fi(tmp.toFile()));
        Files.move(tmp, file(id), ATOMIC_MOVE);
        pointTo(id);
        int keep = manual ? 24 : 16;
        for (String old : ids(manual ? manualId : autoId)) {
            if (!old.equals(current) && --keep < 1) Files.deleteIfExists(file(old));
        }
        return id;
    }

    private void resetWorld() throws IOException {
        var reload = new WorldReloader();
        reload.begin();
        world.loadMap(level, level.applyRules(Gamemode.attack));
        state.rules = level.applyRules(Gamemode.attack);
        Events.fire(new RulesLoadEvent(state.rules));
        logic.play();
        outcome = "playing";
        state.set(State.paused);
        reload.end();
        save(false);
    }

    private void restore(String id) throws IOException {
        if (!exists(id)) throw new IOException("Invalid checkpoint pointer");
        var reload = new WorldReloader();
        reload.begin();
        SaveIO.load(new Fi(file(id).toFile()));
        outcome = "playing";
        state.set(State.paused);
        reload.end();
        pointTo(id);
    }
}
