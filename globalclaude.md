# Global rules (all projects)

## Before starting work
- Before building, installing or deploying, list your assumptions (target country, currency, language, payment methods, exactly what you'll install) and confirm them with me first. Never guess a market or locale.
- When installing several things (skills, plugins, packages), list every item first, then confirm at the end that each one was installed.
- Before build or deploy work, check prerequisites (SDKs, CLIs, database reachability, logins) and tell me up front about anything that's missing, before writing code.

## Things only I can do
- I run interactive logins myself (`gh auth login`, `railway login`, browser sign-ins, `claude --resume`). Give me the exact command and don't try to run it yourself.
- Before pushing to GitHub, confirm the remote repo exists (`git ls-remote`).

## Environment
- Windows 11. Use PowerShell or Git Bash syntax.

## Secrets
- Never put real passwords, keys or keystores in tracked files. Keep them in gitignored files or env vars. Check `git diff --cached` for secrets before every commit.

## Testing and handoff
- Run the project's tests after changes. All tests must pass before committing or pushing.
- At the end of a multi-step session, update `NEXT_STEPS.md` in the repo root with what's done, what's pending, the manual steps I need to do, and the exact commands to continue.
