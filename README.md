# Generative SDUI

Describe a screen, upload a screenshot, or import DivKit JSON. A Spring Boot server turns it into a validated, versioned UI document that a React client renders as it streams in.

## Run

```bash
./dev.sh
```

Open http://localhost:5173. Without an API key the app runs in **mock mode**: canned screens, and prompts and images are not read.

To use Claude, set the key in the same terminal first. This keeps it out of your shell history:

```bash
read -rs ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY
```

`SDUI_MODEL` changes the model (default `claude-sonnet-5-5`). You need Java 21+, Maven and Node. `env.sh` uses copies in `.tools/` if you keep them there (that folder is not in the repository).

## Test

```bash
source env.sh && (cd server && mvn test) && (cd web && npm test && npm run build)
```

## How it works

```
prompt / image ─► Claude (streaming, structured output) ─┐
DivKit / own JSON ─► Java converter, no LLM ─────────────┴─► validator ─► H2 versions ─► React renderer
```

| Code (`server/src/main/java/dev/sdui/`) | Role |
|---|---|
| `Catalogue` | Component definitions; the JSON schema, prompt and validator derive from it |
| `NodeStreamParser` | Extracts each node from partial JSON |
| `NodeValidator` | Checks types, props, parents, URLs and actions |
| `GenerationService` | Validates while streaming, with one repair attempt |
| `ClaudeGenerator`, `MockGenerator` | The two generators |
| `DivKitConverter` | DivKit subset to our nodes |
| `ScreenService` | Rules for saving and publishing; nothing is stored unvalidated |
| `ScreenController`, `ScreenRepository` | API and storage |
| `McpConfig`, `McpTools` | MCP server and its tools |
| `Workflow`, `AgentRole`, `WorkflowController` | The staged agents and QA checks |
| `DataFetcher` | Guarded API fetching |

Web: `web/src/Studio.tsx` holds the stage screens and `flow.ts` their rules; `Renderer.tsx` draws the nodes; `api.ts` and `sse.ts` read the stream.

## Studio: agents with approval gates

The default **Studio** tab runs a screen through one stage per page. Nothing moves on until you approve it.

```
Your idea ─► PM asks questions ─► Requirements ─► Design ─► Build ─► Test ─► Release
                                      [approve]    [approve]  [approve]  [approve]
                                                              ▲              │
                                                              └─ failures ───┘
```

| Stage | What happens | Your choice |
|---|---|---|
| Questions | The PM asks what it can't guess, at most two rounds | Answer, or tell it to stop asking |
| Requirements | The PM writes numbered requirements and what is out of scope | Edit them, ask for changes, or approve |
| Design | The designer plans sections, shown as a wireframe | Ask for changes or approve |
| Build | The developer streams the real screen | Ask for changes, rebuild or approve |
| Test | QA reviews every requirement; code runs its own checks | Send failures back, release anyway, or approve |
| Release | Publish under a public name | |

- Changing an earlier stage cancels the later work, so a screen can't be released against requirements that changed.
- QA gets one result per requirement. One the model skips counts as failed.
- QA reads the screen definition; it does not click through the screen. The automatic checks cover dead buttons, duplicate field names and broken API bindings.
- Each press calls one agent, so you can see what spends API credit. This is an orchestrated workflow, not autonomous agents.
- The server stores the project but does not run its stages: the browser sends the approved work with each call. The gates guide the user; they are not an access control.

Studio opens on your **projects**: open, rename, duplicate or delete them. A project is saved on the server as you work. Deleting one leaves anything it published live.

The office behind the stages (`web/src/Office.tsx`) shows who has finished and who is working; click a teammate to read their notes.

The **Editor** tab skips the team: the developer only, with follow-up edits, JSON import, history and saved screens.

## API binding

Give a public `https` JSON address. Screens bind with `{{data.field}}`; a container with `"repeat": "data"` draws its children once per item, using `{{item.field}}`. Up to 20 items are shown.

- A summary of the response, with example values, is sent to Claude. Don't use APIs that return private data.
- The server fetches the API: GET only, no auth headers, public addresses only, no redirects, 200 KB limit. DNS rebinding is not fully prevented.
- Published screens fall back to the last good response (held in memory) when the API fails.

## MCP server

AI agents can use the platform through MCP (streamable HTTP) at `http://127.0.0.1:8080/mcp` while the app runs. With the Claude Code CLI:

```bash
claude mcp add --transport http generative-sdui http://127.0.0.1:8080/mcp
```

Tools: `get_component_catalogue`, `list_screens`, `get_screen`, `create_screen`, `validate_screen`, `save_screen`.

- Agents save through `ScreenService`, so invalid screens and unsafe actions are rejected with errors the agent can act on.
- Publishing is not exposed; a person decides what goes live.
- Requests carrying a browser `Origin` or a non-local `Host` are refused. There is still no authentication, so any program on this machine can use it.

## Delivery as DivKit

An app asks for a slot, such as `home`, not for a particular screen, so the screen in that place can change without an app release. The server reads the data API, expands repeats, fills the bindings and returns a DivKit card. Publishing the screen again updates the slot.

- Buttons that are not web links carry `sdui://navigate|submit|showMessage?value=…`, for the app to handle.
- DivKit has no checkbox, so a switch is used.
- An app can have several screens. Each is published under its own public name, a `navigate` button holds that name, and `GET /api/delivery/screens/{name}` returns that screen as DivKit, so the app can open the next one.
- Not yet tried with a DivKit SDK: there are no Android or iOS apps in this project.

## Host a public demo

This app has no sign-in and can spend your API credit, so a public copy is a **demo**: `SDUI_DEMO=true` makes it use canned screens (it never calls Claude, even if a key is set), and it empties all its data every day at 04:00 server time. The Docker image sets this by default.

```bash
docker build -t sdui .
docker run -p 8080:8080 sdui
```

Then open http://localhost:8080. The server serves the web app itself, so there is one thing to run. On a host such as Render, create a web service from this repository, choose the Docker runtime and deploy. The host sets `PORT`, which the server reads. The database is a file (`SDUI_DB`, `/data/sdui` in the image); a demo that is emptied daily does not need a persistent disk.

What a public demo does not have: sign-in, rate limits, or the MCP server (it accepts only local requests). Do not set `ANTHROPIC_API_KEY` for a public copy. For real Claude, run it on your own computer.

## Design decisions

- **Flat node list with parent ids.** Structured outputs don't support recursive schemas, and each node can render as soon as it arrives.
- **Closed set of components and actions.** Model output is data and is never executed.
- **Code for known formats, LLM for unknown input.** DivKit conversion is repeatable and testable.
- **One POST that streams events.** The client reads it with `fetch`.

## API

| Endpoint | Purpose |
|---|---|
| `GET /api/info` | Active generator |
| `GET /api/projects`, `GET`, `PUT`, `DELETE /api/projects/{id}` | Saved Studio projects |
| `GET`, `POST /api/screens` | List or create screens |
| `GET /api/screens/{id}/versions` | Version history |
| `POST /api/screens/{id}/generations` | Generate or edit; streams `node`, `reset`, `done`, `error` |
| `POST /api/workflow/{clarify,requirements,design,test}` | One Studio stage each |
| `POST /api/screens/{id}/build` | Build from approved requirements and design; streams like generations |
| `POST /api/screens/{id}/import` | Import DivKit or our JSON |
| `POST /api/screens/{id}/publish` | Publish a version under a public name; an older version rolls back |
| `GET /api/published/{slug}` | What clients render; supports `ETag` revalidation |
| `PUT /api/slots/{name}` `{slug}` | Put a published screen into a place in the app |
| `GET /api/slots`, `DELETE /api/slots/{name}` | List or empty slots |
| `GET /api/delivery/{slot}` | The slot's screen as DivKit JSON, with data applied |
| `GET /api/delivery/screens/{name}` | Any published screen, by public name, as DivKit JSON |

Open `/?view={slug}` in the web app to see a published screen. It checks for a new version every 3 seconds.

## Limits

- Local use only: no authentication or rate limiting. Don't expose it to a network, since it can spend API credit.
- DivKit support covers container, text, image, gif, input and text with an action. Templates, variables, colours and other elements are dropped or approximated, and reported.
- Edits regenerate the whole screen, keeping ids.
- Form submit and navigation only show a message.
- No mobile client yet.
