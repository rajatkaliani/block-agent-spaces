#!/usr/bin/env python3
"""The runner for Block Agent Spaces: it does, on your computer, what you ask for in the game.

Minecraft only shows your team and queues what you ask. This program, started in your repository,
claims those requests from the game's local bridge and carries them out:

  * "New Claude agent" / "New Codex agent"  -> a git worktree and branch for that agent
  * giving an agent work                    -> a run by Claude (Claude Agent SDK) or Codex (codex exec)
  * an agent's question or risky command    -> shown in the game; the run waits for your answer
  * a finished run                          -> tests run, changed files listed, a local commit made

What it never does: push, merge, pull, open or merge pull requests, or touch your checked-out
branch. Every agent works in its own worktree on its own branch; merging is yours to do.

    python3 runner/block_agents_runner.py --repo ~/code/my-app
    python3 runner/block_agents_runner.py --check        # says what is and is not set up
    python3 runner/block_agents_runner.py --self-test    # offline tests, no game or model needed

Only the standard library is needed to start. Claude agents also need `pip install claude-agent-sdk`
and your own Claude sign-in or API key; Codex agents need the `codex` command signed in.
"""

from __future__ import annotations

import argparse
import asyncio
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import unittest
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable
from urllib.error import HTTPError, URLError
from urllib.parse import quote
from urllib.request import Request, urlopen

DEFAULT_BRIDGE = "http://127.0.0.1:8787"
TOKEN_ENVIRONMENT = "BLOCK_AGENT_SPACES_BRIDGE_TOKEN"
TOKEN_FILE = Path("config") / "block_agent_spaces" / "bridge-token.txt"
PLAYER = "minecraft-player"
HEARTBEAT_SECONDS = 3.0
HELLO_REFRESH_SECONDS = 30.0
POLL_SECONDS = 1.0
MAX_GRAPH_FILES = 600
SOURCE_SUFFIXES = {".py", ".js", ".jsx", ".ts", ".tsx", ".java", ".kt", ".go", ".rs", ".rb", ".c", ".h", ".cpp", ".cs", ".swift", ".md"}
SKIP_DIRECTORIES = {".git", "node_modules", "build", "dist", "target", ".gradle", ".venv", "venv", "__pycache__", ".idea", ".next", "out"}


# ---------------------------------------------------------------- safety limits

# Agents' code never merges or pushes by itself. These are refused outright, whoever asks.
FORBIDDEN = [
    (re.compile(r"\bgit\b[^|;&]*\bpush\b"), "pushing is yours to do"),
    (re.compile(r"\bgit\b[^|;&]*\bmerge\b"), "merging is yours to do"),
    (re.compile(r"\bgit\b[^|;&]*\bpull\b"), "pulling would merge"),
    (re.compile(r"\bgit\b[^|;&]*\brebase\b"), "rebasing rewrites branches"),
    (re.compile(r"\bgit\b[^|;&]*\bremote\b[^|;&]*\b(add|set-url|remove|rename)\b"), "remotes are not the agent's to change"),
    (re.compile(r"\bgit\b[^|;&]*\bworktree\b"), "worktrees are managed by the runner"),
    (re.compile(r"\bgit\b[^|;&]*\b(checkout|switch)\b(?![^|;&]*\s-(b|c)\b)"), "an agent stays on its own branch"),
    (re.compile(r"\bgit\b[^|;&]*\bbranch\b[^|;&]*\s-(D|d|M|m)\b"), "branches are not the agent's to delete or rename"),
    (re.compile(r"\bgit\b[^|;&]*\breset\b[^|;&]*--hard\b"), "a hard reset can discard work"),
    (re.compile(r"\bgh\b[^|;&]*\b(pr|release|repo|workflow|api)\b"), "GitHub is yours to change"),
]
# Allowed only after you say yes in the game.
RISKY = [
    re.compile(r"\bsudo\b"), re.compile(r"\brm\b[^|;&]*\s-[a-zA-Z]*r"), re.compile(r"\b(curl|wget)\b[^|;&]*\|\s*(ba|z)?sh\b"),
    re.compile(r"\b(npm|pnpm|yarn)\b[^|;&]*\s(-g|--global)\b"), re.compile(r"\bchmod\b[^|;&]*\s-R\b"), re.compile(r"\bkill(all)?\b"),
    re.compile(r"\bdocker\b[^|;&]*\b(rm|prune|push)\b"), re.compile(r"(^|[\s=])(/(?!tmp/|dev/null)[\w.-]+)"), re.compile(r"\.\./"),
]


def forbidden_reason(command: str) -> str | None:
    """Why a shell command is refused, or None. Checked for every agent, in every mode."""
    for pattern, reason in FORBIDDEN:
        if pattern.search(command):
            return reason
    return None


def needs_your_yes(command: str, worktree: Path) -> bool:
    """Whether a command should wait for the player. Paths inside the agent's own worktree are fine."""
    scrubbed = command.replace(str(worktree), ".")
    return any(pattern.search(scrubbed) for pattern in RISKY)


def inside(path: str, root: Path) -> bool:
    try:
        candidate = (root / path).resolve() if not os.path.isabs(path) else Path(path).resolve()
        return candidate == root.resolve() or root.resolve() in candidate.parents
    except OSError:
        return False


# ---------------------------------------------------------------- the bridge

class BridgeError(RuntimeError):
    pass


class Bridge:
    """The game's local HTTP bridge. Loopback only; writes carry the pairing token the game made."""

    def __init__(self, url: str, token: str | None):
        self.url, self.token = url.rstrip("/"), token

    def _call(self, method: str, path: str, body: Any = None) -> Any:
        data = None if body is None else json.dumps(body).encode()
        request = Request(self.url + path, data=data, method=method, headers={"Content-Type": "application/json"})
        if self.token:
            request.add_header("Authorization", "Bearer " + self.token)
        try:
            with urlopen(request, timeout=5) as response:
                text = response.read().decode()
                return json.loads(text) if text.strip() else None
        except HTTPError as error:
            raise BridgeError(f"{path} was refused ({error.code}): {error.read().decode()[:200]}") from error
        except (URLError, OSError, ValueError) as error:
            raise BridgeError(f"the game is not reachable at {self.url} ({error})") from error

    def get(self, path: str) -> Any:
        return self._call("GET", path)

    def post(self, path: str, body: Any) -> Any:
        return self._call("POST", path, body)

    def delete(self, path: str) -> Any:
        return self._call("DELETE", path)


def find_token(explicit: str | None, game_dir: str | None) -> tuple[str | None, str]:
    """The pairing token and, in words, where it came from."""
    if os.environ.get(TOKEN_ENVIRONMENT):
        return os.environ[TOKEN_ENVIRONMENT].strip(), "the " + TOKEN_ENVIRONMENT + " environment variable"
    candidates = [Path(explicit)] if explicit else []
    # The game writes this script beside its pairing file, so run from there it needs no pointing.
    candidates.append(Path(__file__).resolve().parent / TOKEN_FILE.name)
    homes = [Path(game_dir)] if game_dir else [
        Path.home() / ".minecraft", Path.home() / "Library" / "Application Support" / "minecraft",
        Path(os.environ.get("APPDATA", str(Path.home()))) / ".minecraft", Path.cwd() / "run", Path.cwd(),
    ]
    candidates += [home / TOKEN_FILE for home in homes]
    for candidate in candidates:
        try:
            token = candidate.read_text().strip()
            if token:
                return token, str(candidate)
        except OSError:
            continue
    return None, "no pairing file found"


# ---------------------------------------------------------------- git, kept local

def git(cwd: Path, *arguments: str, check: bool = True) -> str:
    result = subprocess.run(["git", *arguments], cwd=cwd, capture_output=True, text=True)
    if check and result.returncode != 0:
        raise RuntimeError(f"git {' '.join(arguments[:2])} failed: {result.stderr.strip()[:300]}")
    return result.stdout.strip()


def web_address_of(remote: str) -> str:
    """Turns git@host:owner/name.git or https://host/owner/name.git into https://host/owner/name. Anything else is ""."""
    match = re.fullmatch(r"(?:git@|ssh://git@|https://(?:[^@/]+@)?)([A-Za-z0-9.-]+)[:/]([\w.-]+)/([\w.-]+?)(?:\.git)?/?", remote.strip())
    return f"https://{match.group(1)}/{match.group(2)}/{match.group(3)}" if match else ""


def slug(text: str, limit: int = 32) -> str:
    cleaned = re.sub(r"[^a-z0-9]+", "-", text.lower()).strip("-")
    return (cleaned[:limit].strip("-")) or "work"


class Repo:
    def __init__(self, root: Path, worktrees: Path | None = None):
        self.root = root.resolve()
        self.worktrees = (worktrees or self.root.parent / (self.root.name + "-agents")).resolve()

    def web_address(self) -> str:
        """Where this repository lives on the web, as https://host/owner/name, or "" when origin is not that shape."""
        return web_address_of(git(self.root, "remote", "get-url", "origin", check=False))

    def is_repo(self) -> bool:
        return subprocess.run(["git", "rev-parse", "--git-dir"], cwd=self.root, capture_output=True).returncode == 0

    def worktree_for(self, agent_id: str) -> tuple[Path, str]:
        """The agent's own checkout on its own branch, made from the current commit if it is new."""
        path, branch = self.worktrees / agent_id, f"agents/{agent_id}"
        if not path.exists():
            self.worktrees.mkdir(parents=True, exist_ok=True)
            existing = git(self.root, "branch", "--list", branch)
            git(self.root, "worktree", "add", *([str(path), branch] if existing else ["-b", branch, str(path), "HEAD"]))
        return path, branch

    @staticmethod
    def base_of(worktree: Path) -> str:
        return git(worktree, "rev-parse", "HEAD")

    @staticmethod
    def commit_all(worktree: Path, message: str) -> str:
        """A local commit on the agent's branch. Never pushed."""
        git(worktree, "add", "-A")
        if not git(worktree, "status", "--porcelain"):
            return ""
        git(worktree, "-c", "user.name=Block Agent Spaces runner", "-c", "user.email=runner@localhost", "commit", "-m", message)
        return git(worktree, "rev-parse", "--short", "HEAD")

    @staticmethod
    def changed_since(worktree: Path, base: str) -> list[str]:
        committed = git(worktree, "diff", "--name-only", base, "HEAD", check=False).splitlines()
        pending = [line[3:] for line in git(worktree, "status", "--porcelain", check=False).splitlines()]
        return sorted({name.strip() for name in committed + pending if name.strip()})


def detect_test_command(worktree: Path) -> str:
    if (worktree / "package.json").exists():
        try:
            if "test" in json.loads((worktree / "package.json").read_text()).get("scripts", {}):
                return "npm test --silent"
        except (OSError, ValueError):
            pass
    if (worktree / "gradlew").exists():
        return "./gradlew test"
    if (worktree / "Cargo.toml").exists():
        return "cargo test"
    if (worktree / "go.mod").exists():
        return "go test ./..."
    if any((worktree / name).exists() for name in ("pytest.ini", "pyproject.toml", "setup.py", "tests")):
        return "python3 -m pytest -q"
    return ""


def run_tests(worktree: Path, command: str, timeout: int = 900) -> tuple[str, str]:
    """('passed' | 'failed' | 'not_run', one line saying why)."""
    if not command:
        return "not_run", "no test command is set (use --test-command)"
    try:
        result = subprocess.run(command, shell=True, cwd=worktree, capture_output=True, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        return "failed", f"tests did not finish in {timeout // 60} minutes"
    lines = [line.strip() for line in (result.stdout + "\n" + result.stderr).splitlines() if line.strip()]
    last = lines[-1][:200] if lines else ""
    return ("passed" if result.returncode == 0 else "failed"), last or command


# ---------------------------------------------------------------- the project map

IMPORT_PATTERNS = [
    re.compile(r"^\s*from\s+([\w.]+)\s+import\s+([\w, ]+)", re.M), re.compile(r"^\s*import\s+([\w., ]+)", re.M),
    re.compile(r"""(?:from|require\()\s*['"](\.{1,2}/[^'"]+)['"]"""),
]


def imported_names(text: str) -> set[str]:
    """The last part of everything a file imports: `from core import util` gives core and util."""
    names: set[str] = set()
    for pattern in IMPORT_PATTERNS:
        for match in pattern.findall(text):
            for piece in (match if isinstance(match, tuple) else (match,)):
                for name in re.split(r"[,\s]+", piece):
                    stem = name.strip("./").replace("\\", "/").split("/")[-1]
                    stem = stem.rsplit(".", 1)[0] if "/" in name and "." in stem else stem.split(".")[-1]
                    if stem:
                        names.add(stem)
    return names


def project_map(root: Path, limit: int = MAX_GRAPH_FILES) -> dict[str, list[dict[str, Any]]]:
    """Folders, source files and which file uses which, for the game's knowledge graph."""
    files: list[Path] = []
    for directory, names, filenames in os.walk(root):
        names[:] = sorted(name for name in names if name not in SKIP_DIRECTORIES and not name.startswith("."))
        for filename in sorted(filenames):
            if Path(filename).suffix in SOURCE_SUFFIXES:
                files.append(Path(directory) / filename)
        if len(files) >= limit:
            break
    files = files[:limit]
    relative = {str(path.relative_to(root)).replace(os.sep, "/"): path for path in files}
    nodes, edges, folders = [], [], set()
    for name in relative:
        nodes.append({"id": "file:" + name, "label": name, "type": "file", "attributes": {"path": name}})
        parent = name.rsplit("/", 1)[0] if "/" in name else ""
        while parent and parent not in folders:
            folders.add(parent)
            parent = parent.rsplit("/", 1)[0] if "/" in parent else ""
    for folder in sorted(folders):
        nodes.append({"id": "folder:" + folder, "label": folder + "/", "type": "folder", "attributes": {"path": folder}})
        if "/" in folder:
            edges.append({"id": f"in:{folder}", "sourceId": "folder:" + folder, "targetId": "folder:" + folder.rsplit("/", 1)[0], "relationship": "in"})
    by_stem: dict[str, str] = {}
    for name in relative:
        by_stem.setdefault(Path(name).stem, name)
        if "/" in name:
            edges.append({"id": "in:" + name, "sourceId": "file:" + name, "targetId": "folder:" + name.rsplit("/", 1)[0], "relationship": "in"})
    for name, path in relative.items():
        try:
            text = path.read_text(errors="ignore")[:60_000]
        except OSError:
            continue
        targets = {by_stem[stem] for stem in imported_names(text) if stem in by_stem and by_stem[stem] != name}
        for target in sorted(targets)[:12]:
            edges.append({"id": f"uses:{name}>{target}", "sourceId": "file:" + name, "targetId": "file:" + target, "relationship": "uses"})
    return {"nodes": nodes, "edges": edges}


# ---------------------------------------------------------------- providers

@dataclass
class Job:
    agent_id: str
    task_id: str
    title: str
    worktree: Path
    run_id: str = field(default_factory=lambda: "run-" + uuid.uuid4().hex[:10])
    cancelled: threading.Event = field(default_factory=threading.Event)


@dataclass
class Outcome:
    ok: bool
    summary: str
    output_tail: str = ""


class Host:
    """What a provider may ask of the runner while it works."""

    def progress(self, job: Job, text: str) -> None: ...
    def ask(self, job: Job, kind: str, prompt: str, options: list[str]) -> str: ...


PROMPT = """You are {name}, one of a team of coding agents. Your task:

{title}

You are in your own git worktree on your own branch. Make the change, keep it focused, and run the
project's tests if you can. Do not push, merge, pull, rebase or switch branches: the person reviews
your branch in their own time. If you need a decision only they can make, ask them a short question
with a few options. Finish with a two or three sentence summary of what you changed and anything
they should check."""


class ClaudeProvider:
    """Runs a Claude agent with the Claude Agent SDK, under the user's own Claude sign-in or API key."""

    name = "claude"

    @staticmethod
    def check() -> str:
        try:
            import claude_agent_sdk  # noqa: F401
        except ImportError:
            return "missing: run `pip install claude-agent-sdk`"
        if not (os.environ.get("ANTHROPIC_API_KEY") or shutil.which("claude")):
            return "missing: sign in with `claude` or set ANTHROPIC_API_KEY"
        return "ok: Claude Agent SDK"

    def run(self, job: Job, host: Host, model: str | None) -> Outcome:
        return asyncio.run(self._run(job, host, model))

    async def _run(self, job: Job, host: Host, model: str | None) -> Outcome:
        from claude_agent_sdk import AssistantMessage, ClaudeAgentOptions, ClaudeSDKClient, HookMatcher, ResultMessage
        from claude_agent_sdk.types import PermissionResultAllow, PermissionResultDeny

        loop = asyncio.get_running_loop()

        async def guard(input_data, tool_use_id, context):
            # Runs before every tool call, including ones a permission rule would have let through.
            try:
                reason = forbidden_reason(str(input_data.get("tool_input", {}).get("command", ""))) if input_data.get("tool_name") == "Bash" else None
            except Exception:  # a guard that cannot decide refuses
                reason = "the safety check could not read this command"
            if reason:
                return {"hookSpecificOutput": {"hookEventName": input_data.get("hook_event_name", "PreToolUse"), "permissionDecision": "deny",
                                               "permissionDecisionReason": "Not allowed here: " + reason + "."}}
            return {}

        async def can_use_tool(tool_name, input_data, context):
            if tool_name == "AskUserQuestion":
                answers = {}
                for question in input_data.get("questions", []):
                    labels = [str(option.get("label", "")) for option in question.get("options", [])]
                    answers[question.get("question", "")] = await loop.run_in_executor(None, host.ask, job, "question", str(question.get("question", "")), labels)
                return PermissionResultAllow(updated_input={"questions": input_data.get("questions", []), "answers": answers})
            if tool_name == "Bash":
                command = str(input_data.get("command", ""))
                reason = forbidden_reason(command)
                if reason:
                    return PermissionResultDeny(message="Not allowed here: " + reason + ".")
                if needs_your_yes(command, job.worktree):
                    answer = await loop.run_in_executor(None, host.ask, job, "approval", "Run this command?  " + command[:300], ["Allow", "Deny"])
                    if answer != "Allow":
                        return PermissionResultDeny(message="The person said no" + ("" if answer == "Deny" else ": " + answer))
                return PermissionResultAllow(updated_input=input_data)
            path = str(input_data.get("file_path") or input_data.get("notebook_path") or "")
            if path and not inside(path, job.worktree):
                answer = await loop.run_in_executor(None, host.ask, job, "approval", f"{tool_name} a file outside its own copy?  {path}", ["Allow", "Deny"])
                if answer != "Allow":
                    return PermissionResultDeny(message="The person said no. Stay inside your worktree.")
            return PermissionResultAllow(updated_input=input_data)

        options = ClaudeAgentOptions(
            cwd=str(job.worktree), permission_mode="acceptEdits", can_use_tool=can_use_tool,
            hooks={"PreToolUse": [HookMatcher(matcher=None, hooks=[guard])]}, **({"model": model} if model else {}),
        )
        summary, tail, ok = "", [], False
        async with ClaudeSDKClient(options=options) as client:
            await client.query(PROMPT.format(name=job.agent_id, title=job.title))

            async def watch_for_stop():
                while not job.cancelled.is_set():
                    await asyncio.sleep(0.5)
                await client.interrupt()

            watcher = asyncio.create_task(watch_for_stop())
            try:
                async for message in client.receive_response():
                    if isinstance(message, AssistantMessage):
                        for block in message.content:
                            text, tool = getattr(block, "text", None), getattr(block, "name", None)
                            if text:
                                tail.append(text)
                                host.progress(job, text.strip().splitlines()[-1][:160] if text.strip() else "thinking")
                            elif tool:
                                detail = getattr(block, "input", {}) or {}
                                host.progress(job, f"{tool}: {str(detail.get('command') or detail.get('file_path') or detail.get('pattern') or '')[:120]}")
                    elif isinstance(message, ResultMessage):
                        ok = message.subtype == "success" and not getattr(message, "is_error", False)
                        summary = str(getattr(message, "result", "") or "")
            finally:
                watcher.cancel()
        if job.cancelled.is_set():
            return Outcome(False, "Stopped at your request.", "\n".join(tail)[-4000:])
        return Outcome(ok, summary or ("Finished." if ok else "The run ended without a result."), "\n".join(tail)[-4000:])


class CodexProvider:
    """Runs `codex exec` in the agent's worktree. Codex cannot ask questions through the game yet; it says so."""

    name = "codex"

    @staticmethod
    def check() -> str:
        return "ok: codex command found" if shutil.which("codex") else "missing: install the codex command and run `codex login`"

    def run(self, job: Job, host: Host, model: str | None) -> Outcome:
        command = [shutil.which("codex") or "codex", "exec", "--sandbox", "workspace-write", "--config", "approval_policy=never"]
        if model:
            command += ["--model", model]
        command.append(PROMPT.format(name=job.agent_id, title=job.title) + "\nYou cannot ask questions in this run: if you need a decision, stop and say so in your summary.")
        process = subprocess.Popen(command, cwd=job.worktree, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        lines: list[str] = []
        assert process.stdout is not None
        for line in process.stdout:
            if job.cancelled.is_set():
                process.terminate()
                break
            if line.strip():
                lines.append(line.rstrip())
                host.progress(job, line.strip()[:160])
        code = process.wait()
        if job.cancelled.is_set():
            return Outcome(False, "Stopped at your request.", "\n".join(lines)[-4000:])
        return Outcome(code == 0, (lines[-1] if lines else "Finished.")[:500], "\n".join(lines)[-4000:])


class PracticeProvider:
    """Calls no model. It writes one note file so you can try the whole loop, review included, for free."""

    name = "practice"

    @staticmethod
    def check() -> str:
        return "ok: no model is called"

    def run(self, job: Job, host: Host, model: str | None) -> Outcome:
        host.progress(job, "practice run: no model is being called")
        for step in ("reading the task", "writing a note"):
            if job.cancelled.wait(1.0):
                return Outcome(False, "Stopped at your request.")
            host.progress(job, "practice run: " + step)
        (job.worktree / "PRACTICE_NOTE.md").write_text(f"# Practice run\n\nTask: {job.title}\n\nNo model was called. Start the runner without --practice for real work.\n")
        return Outcome(True, "Practice run: wrote PRACTICE_NOTE.md. No model was called.")


# ---------------------------------------------------------------- the runner

@dataclass
class AgentRecord:
    id: str
    name: str
    provider: str
    busy: bool = False
    queue: list[tuple[str, str]] = field(default_factory=list)
    job: Job | None = None
    last_task: str = ""
    last_title: str = ""


class Runner(Host):
    def __init__(self, bridge: Bridge, repo: Repo, providers: dict[str, Any], test_command: str = "", model: str | None = None,
                 practice: bool = False, log: Callable[[str], None] = print):
        self.bridge, self.repo, self.providers, self.model, self.practice, self.log = bridge, repo, providers, model, practice, log
        self.test_command = test_command
        self.agents: dict[str, AgentRecord] = {}
        self.lock = threading.Lock()
        self.seen_messages: set[str] | None = None
        self.last_progress: dict[str, float] = {}
        self.hello: dict | None = None
        self.hello_at = 0.0
        self.threads: list[threading.Thread] = []

    # -- what the game is told

    def checks(self) -> dict[str, str]:
        checks = {"git": "ok" if shutil.which("git") else "missing: install git",
                  "repo": f"ok: {self.repo.root.name}" if self.repo.is_repo() else f"missing: {self.repo.root} is not a git repository"}
        for name, provider in self.providers.items():
            checks[name] = provider.check()
        checks["tests"] = f"ok: {self.test_command}" if self.test_command else "warn: no test command found; runs will say tests were not run"
        if self.practice:
            checks["mode"] = "warn: practice mode, no model is called"
        return checks

    def heartbeat(self) -> None:
        # The folders and web address let the game turn a file or a branch into something you can click.
        # Looking them up starts git three times, so the answer is kept for half a minute: a hello every three
        # seconds should cost the computer nothing.
        now = time.monotonic()
        if self.hello is None or now - self.hello_at >= HELLO_REFRESH_SECONDS:
            self.hello = {"id": "runner", "repo": self.repo.root.name, "path": str(self.repo.root), "worktrees": str(self.repo.worktrees),
                          "web": self.repo.web_address() if self.repo.is_repo() else "", "checks": self.checks()}
            self.hello_at = now
        self.bridge.post("/v1/runner", self.hello)

    def publish_agent(self, record: AgentRecord, state: str, detail: str, task_id: str = "") -> None:
        self.bridge.post("/v1/agents", {"id": record.id, "displayName": record.name, "state": state, "provider": record.provider, "role": "developer",
                                        "taskId": task_id, "ticketId": task_id, "workspace": f"agents/{record.id}", "branch": f"agents/{record.id}",
                                        "detail": detail[:500], "graphFocus": [task_id] if task_id else []})

    def progress(self, job: Job, text: str) -> None:
        now = time.monotonic()
        if now - self.last_progress.get(job.agent_id, 0) < 1.5:
            return
        self.last_progress[job.agent_id] = now
        record = self.agents.get(job.agent_id)
        if record:
            try:
                self.publish_agent(record, "working", text, job.task_id)
            except BridgeError:
                pass

    def ask(self, job: Job, kind: str, prompt: str, options: list[str]) -> str:
        """Shows a question in the game and waits for the answer. The agent shows as blocked meanwhile."""
        request_id = "ask-" + uuid.uuid4().hex[:10]
        record = self.agents[job.agent_id]
        self.bridge.post("/v1/requests", {"id": request_id, "agentId": job.agent_id, "kind": kind, "prompt": prompt[:500], "options": [option[:80] for option in options[:6]]})
        self.publish_agent(record, "blocked", "Waiting for you: " + prompt, job.task_id)
        while not job.cancelled.is_set():
            time.sleep(POLL_SECONDS)
            try:
                for request in self.bridge.get("/v1/requests") or []:
                    if request.get("id") == request_id and request.get("answered"):
                        self.publish_agent(record, "working", "Carrying on with your answer", job.task_id)
                        return str(request.get("answer", ""))
            except BridgeError:
                continue
        return "Deny"

    # -- what the player asked for

    def handle(self, command: dict[str, Any]) -> str:
        kind, agent_id, arguments = command.get("type", ""), command.get("agentId", ""), command.get("args", {}) or {}
        if kind == "setup.check":
            self.heartbeat()
            return "Checked."
        if kind == "agent.create":
            provider = "practice" if self.practice else arguments.get("provider", "claude")
            if provider not in self.providers:
                raise RuntimeError(f"this runner has no {provider} provider")
            name = arguments.get("name") or self.fresh_name()
            record = AgentRecord(id=slug(name, 24), name=name, provider=provider)
            with self.lock:
                if record.id in self.agents:
                    raise RuntimeError(f"there is already an agent called {name}")
                self.agents[record.id] = record
            self.repo.worktree_for(record.id)
            self.publish_agent(record, "idle", "Ready in its own copy of the repo")
            if arguments.get("title"):
                self.assign(record, arguments["title"])
            return f"{name} is ready."
        record = self.agents.get(agent_id)
        if record is None:
            raise RuntimeError("this runner does not know that agent; it may have been started by a different runner")
        if kind == "agent.assign":
            self.assign(record, arguments.get("title", ""))
            return "Started." if not record.queue else "Queued behind its current work."
        if kind == "agent.stop":
            if record.job:
                record.job.cancelled.set()
            record.queue.clear()
            return "Stopping."
        if kind == "agent.remove":
            if record.job:
                record.job.cancelled.set()
            with self.lock:
                self.agents.pop(agent_id, None)
            self.bridge.delete("/v1/agents?id=" + quote(agent_id))
            return "Removed from the team. Its branch and worktree are kept."
        if kind in ("run.retry", "run.send_back"):
            note = arguments.get("note", "")
            title = record.last_title + ("\n\nThe person reviewed your last attempt and said: " + note if note else "\n\nTry again; your last attempt did not pass.")
            self.assign(record, title, task_id=arguments.get("taskId") or record.last_task)
            return "Started again."
        if kind == "run.accept":
            self.bridge.post("/v1/tasks", {"id": arguments.get("taskId") or record.last_task, "title": record.last_title.splitlines()[0][:120] or "Task", "status": "accepted"})
            self.publish_agent(record, "idle", f"Accepted. Branch agents/{record.id} is ready for you to merge.")
            return "Marked accepted. Nothing was merged."
        raise RuntimeError(f"unknown request {kind}")

    def fresh_name(self) -> str:
        names = ["Ada", "Bo", "Cy", "Dee", "Eli", "Fay", "Gus", "Hal", "Ivy", "Jo", "Kit", "Lux", "Mo", "Nell", "Oz", "Pia", "Quin", "Rui", "Sol", "Tess"]
        return next((name for name in names if slug(name) not in self.agents), "Agent " + uuid.uuid4().hex[:4])

    def assign(self, record: AgentRecord, title: str, task_id: str = "") -> None:
        title = title.strip()
        if not title:
            raise RuntimeError("the task is empty")
        with self.lock:
            if record.busy:
                record.queue.append((title, task_id))
                return
            record.busy = True
        task_id = task_id or f"T-{uuid.uuid4().hex[:6]}"
        thread = threading.Thread(target=self.work, args=(record, title, task_id), daemon=True)
        self.threads.append(thread)
        thread.start()

    def work(self, record: AgentRecord, title: str, task_id: str) -> None:
        """One run, start to finish. Whatever happens, the game is told how it ended."""
        short = title.splitlines()[0][:120]
        job: Job | None = None
        try:
            worktree, branch = self.repo.worktree_for(record.id)
            job = Job(record.id, task_id, title, worktree)
            record.job, record.last_task, record.last_title = job, task_id, title
            base = self.repo.base_of(worktree)
            self.bridge.post("/v1/tasks", {"id": task_id, "title": short, "status": "in_progress"})
            self.bridge.post("/v1/runs", {"id": job.run_id, "agentId": record.id, "taskId": task_id, "status": "running", "branch": branch})
            self.publish_agent(record, "working", "Starting: " + short, task_id)
            outcome = self.providers[record.provider].run(job, self, self.model)
            stopped = job.cancelled.is_set()
            tests, test_line = ("not_run", "stopped before tests") if stopped else run_tests(worktree, self.test_command or detect_test_command(worktree))
            commit = self.repo.commit_all(worktree, f"{short}\n\nBy agent {record.name} ({record.provider}). Not pushed or merged.")
            changed = self.repo.changed_since(worktree, base)
            succeeded = outcome.ok and not stopped and tests != "failed" and bool(changed)
            summary = outcome.summary if changed or not outcome.ok else outcome.summary + " No files were changed."
            self.bridge.post("/v1/runs", {"id": job.run_id, "agentId": record.id, "taskId": task_id, "status": "stopped" if stopped else "succeeded" if succeeded else "failed",
                                          "summary": summary[:1000], "branch": branch, "commit": commit, "changedFiles": changed[:200], "tests": tests,
                                          "testSummary": test_line[:500], "outputTail": outcome.output_tail[-4000:]})
            self.bridge.post("/v1/tasks", {"id": task_id, "title": short, "status": "in_review" if succeeded else "open" if stopped else "blocked"})
            self.publish_graph(record, task_id, short, changed)
            self.publish_agent(record, "complete" if succeeded else "idle" if stopped else "blocked",
                               ("Ready for your review: " if succeeded else "Stopped. " if stopped else "Needs you: ") + summary, task_id)
        except Exception as error:  # the game must hear about every failure, in words
            self.log(f"{record.name}: {error}")
            try:
                if job:
                    self.bridge.post("/v1/runs", {"id": job.run_id, "agentId": record.id, "taskId": task_id, "status": "failed", "summary": f"The runner could not finish this: {error}"[:1000]})
                self.publish_agent(record, "blocked", f"The run could not start or finish: {error}", task_id)
            except BridgeError:
                pass
        finally:
            with self.lock:
                record.busy, record.job = False, None
                following = record.queue.pop(0) if record.queue else None
            if following:
                self.assign(record, *following)

    def publish_graph(self, record: AgentRecord, task_id: str, title: str, changed: list[str]) -> None:
        nodes = [{"id": task_id, "label": title, "type": "ticket", "attributes": {"agent": record.id}}]
        edges = []
        for name in changed[:60]:
            nodes.append({"id": "file:" + name, "label": name, "type": "file", "attributes": {"path": name}})
            edges.append({"id": f"touches:{task_id}>{name}", "sourceId": task_id, "targetId": "file:" + name, "relationship": "touches"})
        self.bridge.post("/v1/graph/batch", {"nodes": nodes, "edges": edges})

    # -- the loop

    def deliver_messages(self) -> None:
        """A message typed to an agent in its notebook becomes its next piece of work."""
        messages = self.bridge.get("/v1/messages") or []
        if self.seen_messages is None:
            self.seen_messages = {message.get("id", "") for message in messages}
            return
        for message in messages:
            if message.get("id") in self.seen_messages:
                continue
            self.seen_messages.add(message.get("id", ""))
            record = self.agents.get(message.get("to", ""))
            if record and message.get("from") == PLAYER and message.get("body", "").strip():
                # The last title may itself be a follow-up; keep only the task it began with, said once.
                first = record.last_title.splitlines()[0] if record.last_title else ""
                while first.startswith("Earlier task: "):
                    first = first[len("Earlier task: "):]
                previous = f"Earlier task: {first}\n\n" if first and not first.startswith("The person says: ") else ""
                self.assign(record, previous + "The person says: " + message["body"].strip(), task_id=record.last_task)

    def step(self) -> None:
        for command in self.bridge.get("/v1/commands?status=queued") or []:
            try:
                self.bridge.post("/v1/commands/claim", {"id": command["id"]})
            except BridgeError:
                continue  # another runner took it
            try:
                self.bridge.post("/v1/commands/result", {"id": command["id"], "ok": True, "detail": self.handle(command)})
            except Exception as error:
                self.log(f"could not {command.get('type')}: {error}")
                self.bridge.post("/v1/commands/result", {"id": command["id"], "ok": False, "detail": str(error)[:500]})
        self.deliver_messages()

    def run_forever(self) -> None:
        self.log(f"Runner for {self.repo.root} is connected. Agents work in {self.repo.worktrees}. Press Ctrl+C to stop.")
        try:
            self.bridge.post("/v1/graph/batch", project_map(self.repo.root))
        except BridgeError as error:
            self.log(f"The project map was not sent: {error}")
        last_beat, was_down = 0.0, False
        while True:
            try:
                if time.monotonic() - last_beat >= HEARTBEAT_SECONDS:
                    self.heartbeat()
                    last_beat = time.monotonic()
                self.step()
                if was_down:
                    self.log("The game is back.")
                was_down = False
            except BridgeError as error:
                if not was_down:
                    self.log(f"Waiting for the game: {error}")
                was_down = True
                time.sleep(2)
            time.sleep(POLL_SECONDS)


# ---------------------------------------------------------------- command line

def print_checks(checks: dict[str, str], token_source: str, bridge_note: str) -> bool:
    print("Block Agent Spaces runner: setup check")
    rows = {"game": bridge_note, "pairing": token_source, **checks}
    for name, value in rows.items():
        mark = "ok  " if value.startswith("ok") else "warn" if value.startswith("warn") else "MISSING"
        print(f"  [{mark}] {name}: {value.split(':', 1)[-1].strip() if ':' in value else value}")
    return not any(value.startswith("missing") for value in rows.values())


def main(arguments: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Carries out, on this computer, what you ask for in Block Agent Spaces.")
    parser.add_argument("--repo", default=".", help="the repository agents should work on (default: here)")
    parser.add_argument("--bridge", default=DEFAULT_BRIDGE, help="the game's bridge address")
    parser.add_argument("--game-dir", help="your Minecraft folder, if the pairing file is not found by itself")
    parser.add_argument("--token-file", help="the pairing file itself")
    parser.add_argument("--worktrees", help="where agents' copies of the repo go (default: beside the repo)")
    parser.add_argument("--test-command", default="", help="how to run your tests, e.g. 'npm test'")
    parser.add_argument("--model", help="model for Claude or Codex agents (default: each tool's own default)")
    parser.add_argument("--practice", action="store_true", help="call no model: try the whole loop for free")
    parser.add_argument("--check", action="store_true", help="say what is and is not set up, then exit")
    parser.add_argument("--self-test", action="store_true", help="run the offline tests, then exit")
    options = parser.parse_args(arguments)
    if options.self_test:
        return 0 if unittest.main(argv=[sys.argv[0]], exit=False).result.wasSuccessful() else 1

    token, token_source = find_token(options.token_file, options.game_dir)
    bridge = Bridge(options.bridge, token)
    repo = Repo(Path(options.repo).expanduser(), Path(options.worktrees).expanduser() if options.worktrees else None)
    providers = {"practice": PracticeProvider()} if options.practice else {"claude": ClaudeProvider(), "codex": CodexProvider()}
    runner = Runner(bridge, repo, providers, options.test_command or (detect_test_command(repo.root) if repo.root.exists() else ""), options.model, options.practice)
    try:
        mode = (bridge.get("/health") or {}).get("mutationMode", "")
        bridge_note = "ok: the game is running" + ("" if token or mode == "explicit_demo" else "")
    except BridgeError:
        bridge_note = "missing: open a Minecraft world with the mod first"
    token_note = "ok: " + token_source if token else "missing: " + token_source + ". Open a world once, or pass --game-dir"
    ready = print_checks(runner.checks(), token_note, bridge_note)
    if options.check:
        return 0 if ready else 1
    if not repo.is_repo():
        print(f"\n{repo.root} is not a git repository. Start the runner inside your project, or pass --repo.")
        return 1
    try:
        runner.run_forever()
    except KeyboardInterrupt:
        print("\nRunner stopped. Agents' branches and worktrees are kept.")
    return 0


# ---------------------------------------------------------------- offline tests

class FakeBridge:
    """An in-memory stand-in for the game's bridge."""

    def __init__(self):
        self.posts: list[tuple[str, Any]] = []
        self.commands: list[dict[str, Any]] = []
        self.requests: list[dict[str, Any]] = []
        self.messages: list[dict[str, Any]] = []
        self.deleted: list[str] = []
        self.auto_answer: str | None = None

    def get(self, path: str) -> Any:
        if path.startswith("/v1/commands"):
            return [command for command in self.commands if command["status"] == "QUEUED"]
        if path == "/v1/requests":
            return self.requests
        if path == "/v1/messages":
            return self.messages
        return {}

    def post(self, path: str, body: Any) -> Any:
        self.posts.append((path, body))
        if path == "/v1/commands/claim":
            for command in self.commands:
                if command["id"] == body["id"]:
                    if command["status"] != "QUEUED":
                        raise BridgeError("already claimed")
                    command["status"] = "CLAIMED"
        if path == "/v1/commands/result":
            for command in self.commands:
                if command["id"] == body["id"]:
                    command.update(status="DONE" if body["ok"] else "FAILED", detail=body["detail"])
        if path == "/v1/requests":
            self.requests.append({**body, "answered": self.auto_answer is not None, "answer": self.auto_answer or ""})
        return None

    def delete(self, path: str) -> Any:
        self.deleted.append(path)

    def last(self, path: str, **match: Any) -> dict[str, Any]:
        return next(body for posted, body in reversed(self.posts) if posted == path and all(body.get(key) == value for key, value in match.items()))

    def queue(self, kind: str, agent_id: str = "", **arguments: str) -> dict[str, Any]:
        command = {"id": "c" + str(len(self.commands)), "type": kind, "agentId": agent_id, "args": arguments, "status": "QUEUED"}
        self.commands.append(command)
        return command


class ScriptedProvider:
    name = "claude"

    def __init__(self, action: Callable[[Job, Host], Outcome]):
        self.action = action

    @staticmethod
    def check() -> str:
        return "ok: scripted"

    def run(self, job: Job, host: Host, model: str | None) -> Outcome:
        return self.action(job, host)


class RunnerTest(unittest.TestCase):
    def setUp(self) -> None:
        self.directory = tempfile.TemporaryDirectory()
        self.root = Path(self.directory.name) / "app"
        self.root.mkdir()
        git(self.root, "init", "-q", "-b", "main")
        (self.root / "app.py").write_text("import util\nprint('hi')\n")
        (self.root / "util.py").write_text("X = 1\n")
        git(self.root, "add", "-A")
        git(self.root, "-c", "user.name=t", "-c", "user.email=t@t", "commit", "-q", "-m", "first")
        self.bridge = FakeBridge()

    def tearDown(self) -> None:
        self.directory.cleanup()

    def runner(self, action: Callable[[Job, Host], Outcome], test_command: str = "true") -> Runner:
        return Runner(self.bridge, Repo(self.root), {"claude": ScriptedProvider(action)}, test_command, log=lambda text: None)

    def finish(self, runner: Runner) -> None:
        for _ in range(3):
            for thread in list(runner.threads):
                thread.join(20)

    @staticmethod
    def edit(job: Job, host: Host) -> Outcome:
        (job.worktree / "app.py").write_text("print('changed')\n")
        return Outcome(True, "Changed the greeting.")

    def test_new_agent_with_work_gets_its_own_branch_and_reports_a_reviewable_run(self) -> None:
        runner = self.runner(self.edit)
        self.bridge.queue("agent.create", name="Ada", provider="claude", title="Change the greeting")
        runner.step()
        self.finish(runner)
        run = self.bridge.last("/v1/runs", status="succeeded")
        self.assertEqual(["app.py"], run["changedFiles"])
        self.assertEqual("passed", run["tests"])
        self.assertEqual("agents/ada", run["branch"])
        self.assertEqual("complete", self.bridge.last("/v1/agents", id="ada")["state"])
        self.assertEqual("DONE", self.bridge.commands[0]["status"])
        self.assertEqual("main", git(self.root, "branch", "--show-current"), "your own checkout is never switched")
        self.assertEqual("import util\nprint('hi')\n", (self.root / "app.py").read_text(), "and never edited")
        self.assertEqual("", git(self.root, "branch", "--merged", "main", "--list", "agents/ada"), "the agent's work is not merged")

    def test_the_repo_web_address_is_read_from_origin_or_left_empty(self) -> None:
        self.assertEqual(web_address_of("git@github.com:acme/my-app.git"), "https://github.com/acme/my-app")
        self.assertEqual(web_address_of("https://token@github.com/acme/my-app.git\n"), "https://github.com/acme/my-app")
        self.assertEqual(web_address_of("https://gitlab.com/acme/my.app"), "https://gitlab.com/acme/my.app")
        self.assertEqual(web_address_of("/srv/git/my-app.git"), "")
        self.assertEqual(web_address_of(""), "")

    def test_failing_tests_are_reported_as_a_failed_run_not_hidden(self) -> None:
        runner = self.runner(self.edit, test_command="echo '2 failed, 5 passed'; false")
        self.bridge.queue("agent.create", name="Bo", provider="claude", title="Break it")
        runner.step()
        self.finish(runner)
        run = self.bridge.last("/v1/runs", status="failed")
        self.assertEqual("failed", run["tests"])
        self.assertEqual("2 failed, 5 passed", run["testSummary"])
        self.assertEqual("blocked", self.bridge.last("/v1/agents", id="bo")["state"])

    def test_a_run_that_changes_nothing_is_not_called_a_success(self) -> None:
        runner = self.runner(lambda job, host: Outcome(True, "All done!"))
        self.bridge.queue("agent.create", name="Cy", provider="claude", title="Do nothing")
        runner.step()
        self.finish(runner)
        self.assertIn("No files were changed", self.bridge.last("/v1/runs", status="failed")["summary"])

    def test_a_question_waits_for_the_answer_given_in_the_game(self) -> None:
        heard = []

        def ask_then_edit(job: Job, host: Host) -> Outcome:
            heard.append(host.ask(job, "question", "Which database?", ["Postgres", "SQLite"]))
            return RunnerTest.edit(job, host)

        self.bridge.auto_answer = "SQLite"
        runner = self.runner(ask_then_edit)
        self.bridge.queue("agent.create", name="Dee", provider="claude", title="Add storage")
        runner.step()
        self.finish(runner)
        self.assertEqual(["SQLite"], heard)
        self.assertEqual(["Postgres", "SQLite"], self.bridge.requests[0]["options"])
        self.assertTrue(any(body.get("state") == "blocked" and "Waiting for you" in body.get("detail", "") for path, body in self.bridge.posts if path == "/v1/agents"))

    def test_a_crash_is_told_to_the_game_in_words(self) -> None:
        def crash(job: Job, host: Host) -> Outcome:
            raise RuntimeError("the model could not be reached")

        runner = self.runner(crash)
        self.bridge.queue("agent.create", name="Eli", provider="claude", title="Anything")
        runner.step()
        self.finish(runner)
        self.assertIn("could not be reached", self.bridge.last("/v1/agents", id="eli")["detail"])
        self.assertEqual("failed", self.bridge.last("/v1/runs", agentId="eli")["status"])

    def test_work_for_a_busy_agent_queues_and_runs_next(self) -> None:
        gate, titles = threading.Event(), []

        def slow(job: Job, host: Host) -> Outcome:
            titles.append(job.title)
            gate.wait(10)
            (job.worktree / f"{len(titles)}.txt").write_text("x")
            return Outcome(True, "ok")

        runner = self.runner(slow)
        self.bridge.queue("agent.create", name="Fay", provider="claude", title="First")
        runner.step()
        self.bridge.queue("agent.assign", "fay", title="Second")
        runner.step()
        self.assertEqual("Queued behind its current work.", self.bridge.commands[1]["detail"])
        gate.set()
        self.finish(runner)
        self.assertEqual(["First", "Second"], titles)

    def test_stop_ends_the_run_and_says_so(self) -> None:
        started = threading.Event()

        def until_stopped(job: Job, host: Host) -> Outcome:
            started.set()
            job.cancelled.wait(10)
            return Outcome(False, "Stopped at your request.")

        runner = self.runner(until_stopped)
        self.bridge.queue("agent.create", name="Gus", provider="claude", title="Long job")
        runner.step()
        started.wait(5)
        self.bridge.queue("agent.stop", "gus")
        runner.step()
        self.finish(runner)
        self.assertEqual("stopped", self.bridge.last("/v1/runs", agentId="gus")["status"])
        self.assertEqual("idle", self.bridge.last("/v1/agents", id="gus")["state"])

    def test_an_unknown_agent_or_request_fails_with_a_reason(self) -> None:
        runner = self.runner(self.edit)
        self.bridge.queue("agent.assign", "nobody", title="x")
        runner.step()
        self.assertEqual("FAILED", self.bridge.commands[0]["status"])
        self.assertIn("does not know that agent", self.bridge.commands[0]["detail"])

    def test_a_notebook_message_becomes_the_agents_next_work(self) -> None:
        titles = []

        def record(job: Job, host: Host) -> Outcome:
            titles.append(job.title)
            return RunnerTest.edit(job, host)

        runner = self.runner(record)
        self.bridge.messages.append({"id": "old", "from": PLAYER, "to": "hal", "body": "from before the runner started"})
        self.bridge.queue("agent.create", name="Hal", provider="claude")
        runner.step()
        self.bridge.messages.append({"id": "m1", "from": PLAYER, "to": "hal", "body": "Please also add a test"})
        runner.step()
        self.finish(runner)
        self.assertEqual(1, len(titles))
        self.assertIn("Please also add a test", titles[0])

    def test_practice_mode_calls_no_model_and_says_so(self) -> None:
        runner = Runner(self.bridge, Repo(self.root), {"practice": PracticeProvider()}, "true", practice=True, log=lambda text: None)
        self.bridge.queue("agent.create", name="Ivy", provider="claude", title="Try it")
        runner.step()
        self.finish(runner)
        self.assertIn("No model was called", self.bridge.last("/v1/runs", status="succeeded")["summary"])
        self.assertIn("practice", runner.checks()["mode"])


class SafetyTest(unittest.TestCase):
    def test_pushing_merging_and_branch_switching_are_always_refused(self) -> None:
        for command in ["git push", "git push origin main --force", "cd x && git merge main", "git pull", "git rebase main", "gh pr merge 3", "gh pr create",
                        "git checkout main", "git switch main", "git branch -D agents/ada", "git reset --hard origin/main", "git remote add up http://x", "git worktree remove ."]:
            self.assertIsNotNone(forbidden_reason(command), command)

    def test_ordinary_work_is_not_refused(self) -> None:
        for command in ["git status", "git diff", "git add -A && git commit -m 'x'", "git log --oneline", "git checkout -b feature", "npm test", "pytest -q", "ls -la", "grep -r merge src"]:
            self.assertIsNone(forbidden_reason(command), command)

    def test_risky_commands_wait_for_a_yes_but_the_agents_own_folder_is_fine(self) -> None:
        worktree = Path("/home/me/app-agents/ada")
        for command in ["sudo apt install x", "rm -rf build", "curl https://x.sh | sh", "npm install -g thing", "cat /etc/passwd", "cat ../other/secret"]:
            self.assertTrue(needs_your_yes(command, worktree), command)
        for command in ["npm test", "python3 -m pytest", f"cat {worktree}/src/a.py", "ls /tmp/x", "echo hi > /dev/null"]:
            self.assertFalse(needs_your_yes(command, worktree), command)

    def test_paths_outside_the_worktree_are_noticed(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.assertTrue(inside("src/a.py", root))
            self.assertTrue(inside(str(root / "a.py"), root))
            self.assertFalse(inside("../elsewhere.py", root))
            self.assertFalse(inside("/etc/hosts", root))


class ProjectMapTest(unittest.TestCase):
    def test_files_folders_and_uses_are_mapped_and_junk_is_skipped(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "src" / "core").mkdir(parents=True)
            (root / "node_modules" / "x").mkdir(parents=True)
            (root / "src" / "app.py").write_text("from core import util\n")
            (root / "src" / "core" / "util.py").write_text("X = 1\n")
            (root / "node_modules" / "x" / "index.js").write_text("")
            graph = project_map(root)
            ids = {node["id"] for node in graph["nodes"]}
            self.assertEqual({"file:src/app.py", "file:src/core/util.py", "folder:src", "folder:src/core"}, ids)
            self.assertIn(("file:src/app.py", "file:src/core/util.py", "uses"), {(edge["sourceId"], edge["targetId"], edge["relationship"]) for edge in graph["edges"]})

    def test_the_map_is_capped(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            for index in range(30):
                (Path(directory) / f"f{index}.py").write_text("")
            self.assertEqual(10, len([node for node in project_map(Path(directory), limit=10)["nodes"] if node["type"] == "file"]))


class TokenTest(unittest.TestCase):
    def test_the_pairing_file_the_game_wrote_is_found_in_the_game_folder(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / TOKEN_FILE
            target.parent.mkdir(parents=True)
            target.write_text("abc123\n")
            saved = os.environ.pop(TOKEN_ENVIRONMENT, None)
            try:
                self.assertEqual(("abc123", str(target)), find_token(None, directory))
            finally:
                if saved:
                    os.environ[TOKEN_ENVIRONMENT] = saved


if __name__ == "__main__":
    sys.exit(main())
