package dev.blockagentspaces.client;

import dev.blockagentspaces.BlockAgentSpacesMod;
import dev.blockagentspaces.network.TeamPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The client's copy of the team, plus what is new since the last update so it can be announced once. */
final class ClientTeam {
    private ClientTeam() { }

    private static TeamPayloads.Status status;
    private static long receivedAt;
    private static final Set<String> announcedNeeds = new HashSet<>();
    private static final Set<String> announcedNotices = new HashSet<>();
    private static final Map<String, String> lastNeed = new HashMap<>();
    private static String flash = "";
    private static int flashColour;
    private static long flashUntil;

    static TeamPayloads.Status status() { return status; }
    /** Seconds since the last update arrived, added to every age so the numbers keep counting. */
    static int staleSeconds() { return status == null ? 0 : (int) Math.max(0, (System.currentTimeMillis() - receivedAt) / 1000); }
    static boolean serverSilent() { return status != null && System.currentTimeMillis() - receivedAt > 10_000; }
    static String flash() { return System.currentTimeMillis() < flashUntil ? flash : ""; }
    static int flashColour() { return flashColour; }
    /** Milliseconds since the current news line appeared, and until it goes. */
    static long flashAge() { return 7_000 - (flashUntil - System.currentTimeMillis()); }
    static long flashLeft() { return flashUntil - System.currentTimeMillis(); }

    static List<TeamPayloads.Member> attention() {
        List<TeamPayloads.Member> list = new ArrayList<>();
        if (status == null) return list;
        for (String need : new String[] {"ANSWER", "BLOCKED", "FAILED", "REVIEW"})
            for (TeamPayloads.Member member : status.members()) if (member.need().equals(need)) list.add(member);
        return list;
    }

    static TeamPayloads.Member member(String id) {
        if (status == null) return null;
        for (TeamPayloads.Member member : status.members()) if (member.id().equals(id)) return member;
        return null;
    }

    static void clear() { status = null; announcedNeeds.clear(); announcedNotices.clear(); lastNeed.clear(); flashUntil = 0; }

    static void receive(TeamPayloads.Status update) {
        boolean first = status == null;
        status = update;
        receivedAt = System.currentTimeMillis();
        for (TeamPayloads.Member member : update.members()) {
            String key = member.id() + "|" + member.need() + "|" + member.needId();
            String previous = lastNeed.put(member.id(), member.need());
            if (!member.needsYou() || !announcedNeeds.add(key)) continue;
            // Things already waiting when you join are shown, not sounded all at once.
            if (first) continue;
            boolean review = member.need().equals("REVIEW");
            announce(Ui.needSentence(member), review ? Ui.GREEN : Ui.ALERT, review ? "finished" : member.need().equals("FAILED") ? "failed" : "needs_you");
            if (previous == null) lastNeed.put(member.id(), member.need());
        }
        for (TeamPayloads.Notice notice : update.notices()) {
            if (!notice.kind().equals("failed") || !announcedNotices.add(notice.id()) || first) continue;
            announce(notice.text(), Ui.ALERT, "failed");
        }
    }

    private static void announce(String text, int colour, String sound) {
        flash = text;
        flashColour = colour;
        flashUntil = System.currentTimeMillis() + 7_000;
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(
            SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(BlockAgentSpacesMod.MOD_ID, sound)), 1.0f, 1.0f));
    }
}
