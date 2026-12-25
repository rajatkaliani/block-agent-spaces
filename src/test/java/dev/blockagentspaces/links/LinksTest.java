package dev.blockagentspaces.links;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LinksTest {
    private static final String WEB = "https://github.com/acme/my-app";

    @Test void findsWebAddressesTicketNumbersAndFilesInOrder() {
        List<Links.Link> links = Links.find("See https://example.com/a?b=1, fixes #42 in src/auth/login.py:17.", WEB);
        assertEquals(3, links.size());
        assertEquals("https://example.com/a?b=1", links.get(0).target());
        assertEquals(WEB + "/issues/42", links.get(1).target());
        assertEquals(Links.Kind.FILE, links.get(2).kind());
        assertEquals("src/auth/login.py", links.get(2).target());
        assertEquals(17, links.get(2).line());
    }

    @Test void aTicketNumberIsOnlyALinkWhenTheRepositoryAddressIsKnown() {
        assertTrue(Links.find("fixes #42", "").isEmpty());
        assertTrue(Links.find("fixes #42", "javascript:alert(1)").isEmpty());
    }

    @Test void onlyPlainWebAddressesCount() {
        assertTrue(Links.web("https://github.com/acme/my-app/pull/3").isPresent());
        assertTrue(Links.web("http://localhost:3000/").isPresent());
        for (String bad : new String[] {"file:///etc/passwd", "javascript:alert(1)", "vscode://file/etc/passwd", "https://user:pw@evil.example/", "https:///nohost", "ftp://example.com/x", "", "https://exa mple.com"})
            assertFalse(Links.web(bad).isPresent(), bad);
    }

    @Test void aFileMustExistInsideTheFolder(@TempDir Path temp) throws Exception {
        Path repo = Files.createDirectories(temp.resolve("repo"));
        Path inside = Files.createDirectories(repo.resolve("src")).resolve("a.py");
        Files.writeString(inside, "x");
        Path secret = temp.resolve("secret.txt");
        Files.writeString(secret, "s");

        assertEquals(inside.toRealPath(), Links.file("src/a.py", List.of(repo)).orElseThrow());
        assertEquals(inside.toRealPath(), Links.file(inside.toString(), List.of(repo)).orElseThrow());
        assertTrue(Links.file("src/missing.py", List.of(repo)).isEmpty());
        assertTrue(Links.file("../secret.txt", List.of(repo)).isEmpty());
        assertTrue(Links.file(secret.toString(), List.of(repo)).isEmpty());
        assertTrue(Links.file("src", List.of(repo)).isEmpty());
        assertTrue(Links.file("src/a.py", List.of(temp.resolve("nowhere"))).isEmpty());
    }

    @Test void aSymbolicLinkOutOfTheFolderIsNotFollowed(@TempDir Path temp) throws Exception {
        Path repo = Files.createDirectories(temp.resolve("repo"));
        Path secret = temp.resolve("secret.txt");
        Files.writeString(secret, "s");
        try {
            Files.createSymbolicLink(repo.resolve("escape.txt"), secret);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            return; // This machine cannot make symbolic links; nothing to check.
        }
        assertTrue(Links.file("escape.txt", List.of(repo)).isEmpty());
    }

    @Test void theSecondFolderIsTriedWhenTheFirstHasNoSuchFile(@TempDir Path temp) throws Exception {
        Path copy = Files.createDirectories(temp.resolve("agents/ada")), repo = Files.createDirectories(temp.resolve("repo"));
        Files.writeString(repo.resolve("README.md"), "x");
        assertEquals(repo.resolve("README.md").toRealPath(), Links.file("README.md", List.of(copy, repo)).orElseThrow());
    }

    @Test void theEditorAddressNamesTheFileAndLine(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("my file.py");
        Files.writeString(file, "x");
        String address = Links.editorAddress("", file, 0).orElseThrow();
        assertTrue(address.startsWith("vscode://file/"), address);
        assertTrue(address.endsWith("my%20file.py:1"), address);
        assertTrue(Links.editorAddress("cursor://file{path}:{line}", file, 9).orElseThrow().endsWith("my%20file.py:9"));
        for (String bad : new String[] {"https://evil.example/{path}", "file://{path}", "rm -rf {path}", "vscode://file/fixed"})
            assertFalse(Links.editorAddress(bad, file, 1).isPresent(), bad);
    }

    @Test void aBranchPageNeedsAKnownRepositoryAndAnOrdinaryBranchName() {
        assertEquals(WEB + "/compare/agents/ada?expand=1", Links.branchPage(WEB, "agents/ada").orElseThrow());
        assertTrue(Links.branchPage("", "agents/ada").isEmpty());
        assertTrue(Links.branchPage(WEB, "a b").isEmpty());
        assertTrue(Links.branchPage(WEB, "../../settings").isEmpty());
    }

    @Test void openingNeverGoesThroughAShell() {
        assertEquals(List.of("open", "https://a.example/?x=1&y=2"), Links.openCommand("Mac OS X", "https://a.example/?x=1&y=2"));
        assertEquals(List.of("xdg-open", "vscode://file/x"), Links.openCommand("Linux", "vscode://file/x"));
        assertEquals("rundll32", Links.openCommand("Windows 11", "https://a.example").get(0));
    }
}
