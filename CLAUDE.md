@AGENTS.md

## For Claude Code

- Rules for each area are in `.claude/rules/`. They load when you work on matching files.
- Before calling a change done, run the checks for the area you touched (see "Build and check" above) and say in the pull request what you ran.
- When a change touches something the rider sees, run the app (an emulator with the demo bike is enough) and look at the screen, not only the tests.
- Ask before anything that writes to a real bike, changes the server's data model, or adds a dependency.
