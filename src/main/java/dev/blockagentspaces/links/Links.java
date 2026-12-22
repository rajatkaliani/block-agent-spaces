package dev.blockagentspaces.links;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns words on a screen into things that can be opened: a web address in the browser, a file in the editor,
 * a ticket or branch on the repository's web page.
 *
 * The words often come from an agent, so nothing here trusts them. A web link must be plain http or https and is
 * shown in full before it opens. A file must really exist inside one of the folders the runner works in, after
 * symbolic links are followed, and it is only ever handed to the editor to show, never run.
 */
public final class Links {
    private Links() { }

    public enum Kind { WEB, FILE }

    /** One thing that can be opened: where it sits in the text, the words shown, and what it points at. */
    public record Link(Kind kind, int start, int end, String label, String target, int line) {
        public boolean web() { return kind == Kind.WEB; }
    }

    private static final Pattern WEB = Pattern.compile("https?://[^\\s<>\"'`]+");
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w/#&])#(\\d{1,7})\\b");
    private static final Pattern PATH = Pattern.compile("(?<![\\w./:@-])((?:[\\w.@+-]+/)*[\\w.@+-]+\\.[A-Za-z][\\w]{0,9})(?::(\\d{1,7}))?(?![\\w/])");
    private static final int MAX_LINKS = 12, MAX_LENGTH = 2000;

    /**
     * Everything in a piece of text that could be opened, in the order it appears. Files are only candidates here;
     * {@link #file} decides whether one is real. repoWeb is the repository's web address, or "" when unknown, in
     * which case "#12" is left as plain words.
     */
    public static List<Link> find(String text, String repoWeb) {
        List<Link> found = new ArrayList<>();
        if (text == null || text.isEmpty()) return found;
        boolean[] taken = new boolean[text.length()];
        Matcher web = WEB.matcher(text);
        while (web.find() && found.size() < MAX_LINKS) {
            String raw = web.group().replaceAll("[.,;:!?)\\]}]+$", "");
            Optional<String> safe = web(raw);
            if (safe.isEmpty()) continue;
            add(found, taken, new Link(Kind.WEB, web.start(), web.start() + raw.length(), raw, safe.get(), 0));
        }
        Optional<String> base = web(repoWeb);
        Matcher number = NUMBER.matcher(text);
        while (base.isPresent() && number.find() && found.size() < MAX_LINKS)
            add(found, taken, new Link(Kind.WEB, number.start(), number.end(), number.group(), issue(base.get(), number.group(1)), 0));
        Matcher path = PATH.matcher(text);
        while (path.find() && found.size() < MAX_LINKS)
            add(found, taken, new Link(Kind.FILE, path.start(), path.end(), path.group(), path.group(1), path.group(2) == null ? 0 : Integer.parseInt(path.group(2))));
        found.sort(java.util.Comparator.comparingInt(Link::start));
        return found;
    }

    private static void add(List<Link> found, boolean[] taken, Link link) {
        for (int i = link.start(); i < link.end(); i++) if (taken[i]) return;
        for (int i = link.start(); i < link.end(); i++) taken[i] = true;
        found.add(link);
    }

    /** The address, if it is one a browser can safely be handed: http or https, a real host, no name-and-password part. */
    public static Optional<String> web(String address) {
        if (address == null || address.isBlank() || address.length() > MAX_LENGTH) return Optional.empty();
        try {
            URI uri = new URI(address.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("https") && !scheme.equals("http")) return Optional.empty();
            if (uri.getHost() == null || uri.getHost().isBlank() || uri.getRawUserInfo() != null) return Optional.empty();
            return Optional.of(uri.toASCIIString());
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    /** A ticket or pull request by number; the repository's site sends either to the right page. */
    public static String issue(String repoWeb, String number) { return trimSlash(repoWeb) + "/issues/" + number; }

    /** The page that compares a branch with the default one, which is where a pull request is opened once the branch is pushed. */
    public static Optional<String> branchPage(String repoWeb, String branch) {
        if (branch == null || branch.isBlank() || !branch.matches("[\\w./@+-]{1,200}") || branch.contains("..")) return Optional.empty();
        return web(repoWeb).map(base -> trimSlash(base) + "/compare/" + branch + "?expand=1");
    }

    private static String trimSlash(String text) { return text.endsWith("/") ? text.substring(0, text.length() - 1) : text; }

    /**
     * The real file a reference points at, looked for under each folder in turn. It must exist, be an ordinary file,
     * and still be inside that folder once symbolic links are followed; otherwise there is nothing to open.
     */
    public static Optional<Path> file(String reference, List<Path> roots) {
        if (reference == null || reference.isBlank() || reference.length() > 1024 || reference.indexOf('\0') >= 0) return Optional.empty();
        for (Path root : roots) {
            if (root == null) continue;
            try {
                Path realRoot = root.toRealPath();
                Path asked = Path.of(reference);
                Path candidate = (asked.isAbsolute() ? asked : realRoot.resolve(asked)).normalize();
                if (!candidate.startsWith(realRoot) || !Files.isRegularFile(candidate)) continue;
                Path real = candidate.toRealPath();
                if (real.startsWith(realRoot) && Files.isRegularFile(real)) return Optional.of(real);
            } catch (IOException | InvalidPathException | SecurityException ignored) {
                // Not there, or not readable: not a link.
            }
        }
        return Optional.empty();
    }

    public static final String DEFAULT_EDITOR = "vscode://file{path}:{line}";

    /**
     * The address that asks an editor to show a file. The pattern comes from the player's own settings;
     * {path} is the file with a leading slash and safe characters only, {line} the line (1 when unknown).
     * Only editor-style patterns are accepted, so a setting cannot turn a click into a web request or a program.
     */
    public static Optional<String> editorAddress(String pattern, Path file, int line) {
        String chosen = pattern == null || pattern.isBlank() ? DEFAULT_EDITOR : pattern.trim();
        if (!chosen.matches("[a-z][a-z0-9+.-]{1,30}://[\\w./?=&{}:-]{0,200}") || chosen.startsWith("http") || chosen.startsWith("file:") || !chosen.contains("{path}")) return Optional.empty();
        String path = file.toUri().getRawPath();
        if (path == null || path.isEmpty()) return Optional.empty();
        return Optional.of(chosen.replace("{path}", path).replace("{line}", Integer.toString(Math.max(1, line))));
    }

    /**
     * The command that hands an address to the operating system to open, one argument per piece and never
     * through a shell, so nothing in the address can be read as a command.
     */
    public static List<String> openCommand(String osName, String address) {
        String os = osName == null ? "" : osName.toLowerCase(Locale.ROOT);
        if (os.contains("win")) return List.of("rundll32", "url.dll,FileProtocolHandler", address);
        if (os.contains("mac") || os.contains("darwin")) return List.of("open", address);
        return List.of("xdg-open", address);
    }
}
