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
    public static List<Line> plaque(TeamView.Member member) {
        boolean live = member.known() == TeamView.Known.LIVE;
        int colour = live ? stateColour(member.state().name()) : STONE;
        String icon = member.needsYou() ? needIcon(member.need()) : live ? Looks.icon(member.state().name()) : Looks.icon("UNKNOWN");
        Line name = line(span(icon + " ", member.needsYou() ? ALERT : colour), span(clip(member.name(), 12), WHITE));
        Line state = switch (member.known()) {
            case LIVE -> line(span(member.state().name(), colour), span(" " + Freshness.age(member.ageSeconds()), DIM));
            case LAST_KNOWN -> line(span("WAS " + member.state().name(), STONE));
            case EXAMPLE -> line(span("EXAMPLE", STONE));
        };
        return List.of(name, state);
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

    /** One lane of the ticket board, always the same number of lines so the headers line up. */
    public static List<Line> lane(TicketBoardPlanner.Board board, TicketBoardPlanner.Lane lane) {
        List<Line> lines = new ArrayList<>();
        int total = board.total(lane);
        lines.add(line(span(lane.label(), BRASS), span("  " + total, DIM)));
        List<TicketBoardPlanner.Card> cards = board.cards(lane);
        for (TicketBoardPlanner.Card card : cards) lines.add(line(span(Looks.icon("TICKET") + " ", TEAL), span(clip(card.title().equals("—") ? card.ticketId() : card.title(), 20), WHITE)));
        if (total > cards.size()) lines.add(line(span("+" + (total - cards.size()) + " more", DIM)));
        else if (cards.isEmpty()) lines.add(line(span("nothing here", DIM)));
        while (lines.size() < TicketBoardPlanner.MAX_CARDS_PER_COLUMN + 2) lines.add(line(span(" ", DIM)));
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
