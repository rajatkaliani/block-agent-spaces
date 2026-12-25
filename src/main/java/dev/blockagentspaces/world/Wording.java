package dev.blockagentspaces.world;

import dev.blockagentspaces.team.Freshness;
import dev.blockagentspaces.team.Looks;
import dev.blockagentspaces.team.TeamView;

import java.util.ArrayList;
import java.util.List;

/**
 * The words on everything in the observatory, as coloured pieces of text. Kept free of game types
 * so the exact wording, especially how uncertainty is said, can be tested.
 */
public final class Wording {
    public static final int WHITE = 0xF3F6FC, DIM = 0xA7B2C8, BRASS = 0xE6C36A;
    public static final int AMBER = 0xFFB63A, ALERT = 0xFF6B4A, VIOLET = 0xB69CFF, GREEN = 0x7FE39A, STONE = 0xA0A4AE, TEAL = 0x6FE0D5;

    private Wording() { }

    public record Span(String text, int colour) { }
    public record Line(List<Span> spans) {
        public String plain() { StringBuilder out = new StringBuilder(); spans.forEach(span -> out.append(span.text())); return out.toString(); }
    }

    public static int stateColour(String state) {
        return switch (state) {
            case "WORKING" -> AMBER;
            case "BLOCKED" -> ALERT;
            case "REVIEWING" -> VIOLET;
            case "COMPLETE" -> GREEN;
            default -> STONE;
        };
    }

    /**
     * The large sign above an agent, readable from across the deck: a shape and the name, then one
     * or two words for the state. An uncertain state is never shown bare: it reads WAS WORKING.
     */
    public static List<Line> plaque(TeamView.Member member, int identityColour) {
        boolean live = member.known() == TeamView.Known.LIVE;
        int colour = live ? stateColour(member.state().name()) : STONE;
        String icon = member.needsYou() ? needIcon(member.need()) : live ? Looks.icon(member.state().name()) : Looks.icon("UNKNOWN");
        // First line is who: the agent's own colour and name, which never change. Second line is what: shape and words.
        Line name = line(span("\u25A0 ", identityColour), span(clip(member.name(), 12), WHITE));
        String shape = icon + " ";
        int shapeColour = member.needsYou() ? (member.need() == TeamView.Need.REVIEW ? GREEN : ALERT) : colour;
        Line state = switch (member.known()) {
            // What is needed from the player outranks what the agent last said it was doing, as on the strip.
            case LIVE -> member.needsYou()
                ? line(span(shape + needWords(member.need()), shapeColour), span(" " + Freshness.age(member.ageSeconds()), DIM))
                : line(span(shape + member.state().name(), colour), span(" " + Freshness.age(member.ageSeconds()), DIM));
            case LAST_KNOWN -> line(span(shape + "WAS " + member.state().name(), STONE));
            case EXAMPLE -> line(span(shape + "EXAMPLE", STONE));
        };
        return List.of(name, state);
    }

    private static String needWords(TeamView.Need need) {
        return switch (need) {
            case ANSWER -> "ASKS YOU";
            case BLOCKED -> "BLOCKED";
            case FAILED -> "RUN FAILED";
            case REVIEW -> "REVIEW IT";
            default -> "";
        };
    }

    /** The smaller lines under the sign: what is needed from the player, how old the news is, and the ticket. */
    public static List<Line> caption(TeamView.Member member) {
        List<Line> lines = new ArrayList<>();
        if (member.needsYou()) lines.add(line(span(member.needLabel(), member.need() == TeamView.Need.REVIEW ? GREEN : ALERT)));
        if (member.known() == TeamView.Known.LAST_KNOWN) lines.add(line(span("last known " + Freshness.ago(member.ageSeconds()), STONE)));
        if (member.known() == TeamView.Known.EXAMPLE) lines.add(line(span("not a real agent", STONE)));
        String task = member.taskTitle().isBlank() ? member.taskId() : member.taskTitle();
        if (!task.isBlank()) lines.add(line(span(clip(task, 24), DIM)));
        return lines;
    }

    private static String needIcon(TeamView.Need need) {
        return switch (need) {
            case ANSWER -> Looks.icon("QUESTION");
            case BLOCKED -> Looks.icon("BLOCKED");
            case FAILED -> Looks.icon("FAILED");
            case REVIEW -> Looks.icon("REVIEW");
            case NONE -> "";
        };
    }

    /** How many card lines a lane always has, so every lane's first card starts at the same height. */
    public static final int LANE_LINES = TicketBoardPlanner.MAX_CARDS_PER_COLUMN + 1;

    /** The cards of one lane of the ticket board, then how many more there was no room for. */
    public static List<Line> laneCards(TicketBoardPlanner.Board board, TicketBoardPlanner.Lane lane) {
        List<Line> lines = new ArrayList<>();
        int total = board.total(lane);
        List<TicketBoardPlanner.Card> cards = board.cards(lane);
        for (TicketBoardPlanner.Card card : cards) lines.add(line(span(Looks.icon("TICKET") + " ", TEAL), span(clip(card.title().equals("—") ? card.ticketId() : card.title(), 15), WHITE)));
        if (total > cards.size()) lines.add(line(span("+" + (total - cards.size()) + " more", DIM)));
        else if (cards.isEmpty()) lines.add(line(span("nothing here", DIM)));
        while (lines.size() < LANE_LINES) lines.add(line(span(" ", DIM)));
        return lines;
    }

    /** The big number over a lane: how many tickets are really in it. Blocked work is the only one that alarms. */
    public static List<Line> laneCount(TicketBoardPlanner.Board board, TicketBoardPlanner.Lane lane) {
        int total = board.total(lane);
        boolean alarm = lane == TicketBoardPlanner.Lane.BLOCKED && total > 0;
        return List.of(line(span((alarm ? Looks.icon("BLOCKED") + " " : "") + total, alarm ? ALERT : total == 0 ? DIM : WHITE)));
    }

    public static List<Line> laneLabel(TicketBoardPlanner.Lane lane) { return List.of(line(span(lane.label(), BRASS))); }

    /** The sign on the review desk: how much finished work is waiting, and the key that opens it. */
    public static List<Line> reviewDesk(TeamView.View view) {
        long waiting = view.attention().stream().filter(member -> member.need() == TeamView.Need.REVIEW || member.need() == TeamView.Need.FAILED).count();
        if (waiting == 0) return List.of(line(span("REVIEW DESK", BRASS)), line(span("nothing waiting", DIM)));
        return List.of(line(span("REVIEW DESK", BRASS)), line(span(Looks.icon("REVIEW") + " " + waiting + " waiting", GREEN)), line(span("press N", DIM)));
    }

    /** The sign on the setup post: whether the runner that starts agents is there, in words. */
    public static List<Line> setupPost(TeamView.Source source, long missingChecks, boolean runnerEverSeen) {
        List<Line> lines = new ArrayList<>();
        lines.add(line(span("RUNNER", BRASS)));
        if (!runnerEverSeen) { lines.add(line(span(Looks.icon("OFFLINE") + " NOT CONNECTED", ALERT))); lines.add(line(span("/blockagents setup", DIM))); }
        else if (source.kind() == TeamView.SourceKind.RUNNER_OFFLINE) { lines.add(line(span(Looks.icon("OFFLINE") + " OFFLINE", ALERT))); lines.add(line(span("/blockagents setup", DIM))); }
        else if (missingChecks > 0) { lines.add(line(span(Looks.icon("BLOCKED") + " " + missingChecks + " THING" + (missingChecks == 1 ? "" : "S") + " MISSING", ALERT))); lines.add(line(span("/blockagents setup", DIM))); }
        else lines.add(line(span(Looks.icon("COMPLETE") + " READY", GREEN)));
        return lines;
    }

    /** The large line over the centre when what is shown is not live. Empty when it is. */
    public static List<Line> banner(TeamView.Source source) {
        return switch (source.kind()) {
            case LIVE -> List.of();
            case EXAMPLE -> List.of(line(span(Looks.icon("IDLE") + " EXAMPLE DATA", STONE)), line(span("These are not your agents. Press G to start one.", DIM)));
            case EMPTY -> List.of(line(span("NO AGENTS YET", STONE)), line(span("Press G to give the first one work.", DIM)));
            case SAVED -> List.of(line(span(Looks.icon("OFFLINE") + " SAVED FROM LAST SESSION", ALERT)), line(span("Nothing is connected. States are the last ones known.", DIM)));
            default -> List.of(line(span(Looks.icon("OFFLINE") + " " + source.line(), ALERT)), line(span("States shown are the last ones known.", DIM)));
        };
    }

    public static Line line(Span... spans) { return new Line(List.of(spans)); }
    public static Span span(String text, int colour) { return new Span(text, colour); }
    public static String clip(String text, int max) {
        String single = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return single.length() <= max ? single : single.substring(0, max - 1) + "…";
    }
}
