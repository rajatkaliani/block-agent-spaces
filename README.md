# Block Agent Spaces

Block Agent Spaces is a place to see and steer a team of AI coding agents, built to stay open all day. It is a Fabric mod for Minecraft Java 26.3. The game shows your team and takes your requests; a small runner on your computer starts Claude or Codex agents on your own repository. Git stays the source of truth, and nothing an agent writes is ever merged or pushed for you.

## What it is for

1. **See what every agent is doing, and who is stuck, at a glance.** The observatory gives each agent a station with its own figure. Each agent has one colour and a monogram badge that follow it everywhere (cloak, sign, strip, every list) and never change. State is separate: it shows in pose, lamp, motion and words, never colour alone. A strip at the top of the screen says the same thing wherever you are.
2. **Give an agent work in seconds.** Press `G`, type what should be done, pick an agent or "New Claude agent" / "New Codex agent", press Enter.
3. **Notice when something needs you.** A question, a risky command, a failed run or finished work raises a banner and a sound. Press `N` to answer the oldest one.
4. **Review finished work.** The review screen lists what changed, whether tests passed, and offers accept, send back or retry.
5. **Ask the knowledge graph real questions.** Press `K` and type. For any file or ticket it answers: which agents are near it, what depends on it, what it uses. It stays instant with thousands of nodes. The answer comes as a picture and a list together: a star chart with what uses the node on the left and what it uses on the right, each agent's badge on the star it is working on, and with nothing chosen a chart of the whole project by area. Click a star to step to it.
6. **Get from a fresh install to working agents in minutes.** `/blockagents setup` lists what is done and the exact next step.

The room only shows what is true. If the runner goes quiet, agents turn to stone and are labelled with what they *were* doing; example data is marked as an example and never sits beside real agents.

## Quick start

Requires Minecraft Java **26.3** with Fabric, and JDK 25 to build.

```bash
./gradlew build        # the mod JAR lands in build/libs
./gradlew runClient    # or run it straight from the repo
```

1. In a world, run `/blockagents start`. The observatory (41 by 31 blocks) is built resting above the ground near you. It replaces nothing and never overwrites a block you placed.
2. The setup screen opens by itself. Type your repo folder and press Enter (or pick **Practice mode** to try the whole loop without calling a model). The game starts the runner for you on your own computer: no terminal, and no key or password is ever asked for. It lists what is done and what is missing and updates as things change. After the first time, the runner starts by itself when you enter a world, until you press **Stop runner**. It stops when you leave the world, and what it prints is kept in `config/block_agent_spaces/runner.log`. Until a runner is connected with Claude or Codex signed in (or in practice mode), `G` shows this screen instead of taking work.

   If the game cannot start it (Python 3 is not installed, or the world is hosted on another computer), the screen says why and **Copy command** gives you the same thing to run yourself. `/blockagents setup` prints the list in chat with a click-to-copy command. The runner ships inside the mod and is written to `config/block_agent_spaces/` on first start:

   ```bash
   python3 "<game folder>/config/block_agent_spaces/block_agents_runner.py" --repo ~/code/my-app
   ```

   Add `--practice` to call no model. `--check` says what is and is not set up and exits.
3. Press `G` and give your first piece of work.

Claude agents need `pip install claude-agent-sdk` and your own Claude sign-in or API key. Codex agents need the `codex` command signed in. One of the two is enough.

| Key | Does |
|---|---|
| `G` | Give work |
| `N` | Next thing that needs you |
| `K` | Knowledge graph |
| `H` | Show or hide the team strip |

**Opening things.** Files and links are clickable wherever they appear. A changed file in review, a file in the graph, or a path an agent mentions opens in your editor; a web address, a `#12`, or a branch's pull request page opens in your browser after showing you the full address. `Ctrl+O` does the same from the keyboard. The editor is VS Code unless `config/block_agent_spaces/editor.txt` holds another pattern, for example `cursor://file{path}:{line}`. Only files inside your repository or an agent's copy of it are ever offered, and only http and https addresses.

All four can be rebound in Minecraft's controls. Right-click an agent's figure for its notebook.

## Safety limits

- Each agent works in its own git worktree on its own branch (`agents/<name>`), beside your repository. Your checked-out branch is never touched.
- The runner refuses `git push`, `merge`, `pull`, `rebase`, remote changes and GitHub commands outright, whoever asks. Other risky commands are shown to you in the game and wait for your answer.
- A finished run is tested and committed **locally**. Merging and pushing are yours to do.
- The bridge listens only on this computer (`127.0.0.1:8787`), and writes need the pairing token the game keeps in `config/block_agent_spaces/bridge-token.txt`.

## How it fits together

```text
 Observatory, team strip, screens (the mod)
                  |
     loopback bridge, 127.0.0.1:8787
                  |
   runner  ->  Claude Agent SDK / codex exec  ->  git worktrees
```

The mod holds bounded state (agents, tickets, graph, questions, runs) and queues what you ask. The runner claims those requests, carries them out, and reports back. Any other tool can publish to the same bridge; see [bridge-payloads.json](examples/bridge-payloads.json) and the older adapters in `examples/` and `docs/`. Do not run an older adapter and the runner together, since both answer notebook messages.

## Development

```bash
./gradlew test                                        # unit tests
python3 runner/block_agents_runner.py --self-test     # runner tests, offline
```

All art is original and generated by `tools/art/make_art.py`; nothing extra needs installing. The one thing not drawn here is the interface typeface, [Inter](https://github.com/rsms/inter), bundled under the SIL Open Font License 1.1 with its licence file beside it. The `screenshots` job in `.github/workflows/build.yml` opens the real game, walks through the six jobs above (empty, normal and messy projects, blocked agents, failed runs, runner offline) and prints the screenshots into its log.

## Known limits

- The reviewer role, code review between agents and merging are not built. You review and merge.
- The Claude and Codex paths are covered by offline tests; run `--practice` first on a new machine.

## Project history

The history in this repository starts on October 7, 2026. By the author's account, a further round of development took place between November 15 and December 17, 2026, and that work was lost before it was pushed, so it does not appear in the commit log. The rebuild on the `workshop-redesign` branch began on December 22, 2026, from the same brief. Commit dates in this repository are the dates the commits were actually made.
