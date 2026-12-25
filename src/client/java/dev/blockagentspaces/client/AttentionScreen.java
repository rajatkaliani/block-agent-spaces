package dev.blockagentspaces.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.blockagentspaces.network.ConversationPayloads;
import dev.blockagentspaces.network.TeamPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;

/** Answers the agent that has been waiting longest: its question, its choices, one key each. */
final class AttentionScreen extends UiScreen {
    /** Key codes are not in order in this version of the game, so the number keys are listed. */
    private static final java.util.List<Integer> OPTION_KEYS = java.util.List.of(InputConstants.KEY_1, InputConstants.KEY_2, InputConstants.KEY_3, InputConstants.KEY_4, InputConstants.KEY_5, InputConstants.KEY_6);
    private static final int TAB_KEY = InputConstants.KEY_TAB;
    private final String agentId;
    private final String needId;
    private EditBox reply;
    private String sent = "";
    private int sentTicks;
    private final LinkRow links = new LinkRow();
    private int linkRoom() { return links.isEmpty() ? 0 : LinkRow.HEIGHT + 2; }

    AttentionScreen(TeamPayloads.Member member) {
        super(Component.literal(member.name() + " needs you"));
        this.agentId = member.id();
        this.needId = member.needId();
    }

    private TeamPayloads.Member member() { return ClientTeam.member(agentId); }
    private boolean question() { TeamPayloads.Member m = member(); return m != null && m.need().equals("ANSWER") && m.needId().equals(needId); }
    private int panelW() { return Math.min(400, width - 16); }
    private int panelX() { return (width - panelW()) / 2; }
    private int panelY() { return Math.max(6, height / 2 - 80); }
    /** As tall as what the agent said, within what the window allows, so a short question is a small sheet. */
    private int promptLines() {
        int room = Math.max(2, Math.min(9, (height - panelY() - 120) / 10));
        TeamPayloads.Member m = member();
        int needed = m == null || font == null ? 2 : Ui.split(font, m.needText(), panelW() - 20).size() + 1;
        return Math.max(2, Math.min(room, needed));
    }

    @Override protected void init() {
        TeamPayloads.Member m = member();
        String typed = reply == null ? "" : reply.getValue();
        int x = panelX(), w = panelW();
        links.set(m == null ? "" : m.needText() + "  " + m.taskTitle(), agentId);
        int y = panelY() + 34 + promptLines() * 10 + 6 + linkRoom();
        List<String> options = m == null ? List.of() : m.options();
        if (question() && !options.isEmpty()) {
            int bw = Math.max(60, (w - 20 - (options.size() - 1) * 4) / options.size());
            for (int i = 0; i < options.size(); i++) {
                String option = options.get(i);
                addRenderableWidget(new FlatButton(x + 10 + i * (bw + 4), y, bw, 20, (i + 1) + "   " + Ui.clip(font, option, bw - 24), button -> answer(option)));
            }
            y += 26;
        }
        reply = Ui.field(font, x + 10, y, w - 20, 18, question() ? (options.isEmpty() ? "Type your answer" : "…or type a different answer") : "Tell " + (m == null ? "the agent" : m.name()) + " what to do");
        reply.setMaxLength(400);
        reply.setValue(typed);
        addRenderableWidget(reply);
        if (!question() || options.isEmpty()) setInitialFocus(reply);
    }

    @Override public void tick() {
        super.tick();
        if (!sent.isEmpty() && ++sentTicks > 12) next();
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        arrive(g);
        TeamPayloads.Member m = member();
        int x = panelX(), y = panelY(), w = panelW();
        int h = 34 + promptLines() * 10 + 6 + linkRoom() + (question() && m != null && !m.options().isEmpty() ? 26 : 0) + 24 + 26;
        Ui.panel(g, x, y, w, h);
        Ui.fieldBack(g, reply);
        if (m == null) {
            Ui.text(g, font, "That agent is no longer on the team.", x + 10, y + 10, Ui.DIM);
        } else {
            int position = 1, total = 0;
            List<TeamPayloads.Member> all = ClientTeam.attention();
            for (int i = 0; i < all.size(); i++) { total++; if (all.get(i).id().equals(agentId)) position = i + 1; }
            Ui.text(g, font, Ui.icon(m), x + 10, y + 9, Ui.colour(m));
            String title = m.name() + (question() ? " asks" : m.need().equals("BLOCKED") ? " is blocked" : " is carrying on");
            Ui.text(g, font, title, x + 22 + Ui.badge(g, font, m.id(), x + 22, y + 9), y + 9, Ui.TEXT);
            String place = total > 1 ? position + " of " + total + " waiting" : "";
            Ui.text(g, font, place, x + w - 10 - Ui.width(font, place), y + 9, Ui.FAINT);
            String context = (m.taskTitle().isBlank() ? m.taskId() : m.taskTitle());
            Ui.text(g, font, Ui.clip(font, (context.isBlank() ? "" : "on: " + context + "   ") + (m.live() ? "" : "last heard " + dev.blockagentspaces.team.Freshness.ago(m.ageSeconds() + (long) ClientTeam.staleSeconds())), w - 20), x + 10, y + 21, Ui.FAINT);
            String body = !sent.isEmpty() ? sent : m.needsYou() ? m.needText() : "Nothing is waiting on you here any more.";
            Ui.wrapped(g, font, body.isBlank() ? "(the agent gave no details)" : body, x + 10, y + 34, w - 20, sent.isEmpty() ? Ui.TEXT : Ui.GREEN, promptLines());
        }
        if (!links.isEmpty()) links.draw(g, font, x + 10, y + 34 + promptLines() * 10 + 4, w - 20, mx, my);
        int hy = y + h - 16;
        if (!links.said().isEmpty()) Ui.text(g, font, Ui.clip(font, links.said(), w - 20), x + 10, hy - 12, Ui.DIM);
        int hx = Ui.key(g, font, "Enter", "Send", x + 10, hy);
        if (question() && m != null && !m.options().isEmpty()) hx = Ui.key(g, font, "1-" + m.options().size(), "Pick", hx, hy);
        hx = Ui.key(g, font, "Tab", "Next", hx, hy);
        if (!links.isEmpty()) hx = Ui.key(g, font, "Ctrl+O", "Open link", hx, hy);
        Ui.key(g, font, "Esc", "Later", hx, hy);
        super.extractRenderState(g, mx, my, delta);
        settle(g);
    }

    @Override public boolean keyPressed(KeyEvent event) {
        TeamPayloads.Member m = member();
        if (event.key() == TAB_KEY) { next(); return true; }
        if (event.key() == com.mojang.blaze3d.platform.InputConstants.KEY_O && event.hasControlDown() && links.openFirst(this)) return true;
        if (event.isConfirmation() && reply != null && !reply.getValue().isBlank()) { send(reply.getValue().trim()); return true; }
        if (question() && m != null && reply != null && reply.getValue().isEmpty()) {
            int index = OPTION_KEYS.indexOf(event.key());
            if (index >= 0 && index < m.options().size()) { answer(m.options().get(index)); return true; }
        }
        return super.keyPressed(event);
    }

    @Override public boolean mouseClicked(net.minecraft.client.input.MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == 0 && links.click(event.x(), event.y(), this)) return true;
        return super.mouseClicked(event, doubleClick);
    }

    private void send(String text) {
        if (question()) answer(text);
        else {
            ClientPlayNetworking.send(new ConversationPayloads.Send(agentId, text.length() > 400 ? text.substring(0, 400) : text, UUID.randomUUID().toString()));
            sent = "Sent to the agent: " + text;
            reply.setValue("");
        }
    }

    private void answer(String text) {
        ClientPlayNetworking.send(new TeamPayloads.Answer(needId, text));
        sent = "You answered: " + text;
        if (reply != null) reply.setValue("");
    }

    /** Moves to whoever else is waiting, or back to the game when nobody is. */
    private void next() {
        List<TeamPayloads.Member> all = ClientTeam.attention();
        for (TeamPayloads.Member candidate : all) {
            if (candidate.id().equals(agentId)) continue;
            BlockAgentSpacesClient.openFor(candidate);
            return;
        }
        onClose();
    }

    @Override public boolean isPauseScreen() { return false; }
}
