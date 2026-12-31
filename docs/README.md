# Documentation

| Document | What is in it |
|---|---|
| [INCIDENTS.md](INCIDENTS.md) | Eleven real failures: symptom, wrong theories, root cause, fix, and what each one changed. **Start here** if you want to see how the system got its shape. |
| [ARCHITECTURE.md](ARCHITECTURE.md) | The design and the reasons behind it: recording pipeline, upload and retention, resilience, health signals, the app. |
| [ROADMAP.md](ROADMAP.md) | Where the project stands and what comes next (snapshot of 2026-10-22). |

Working documents, kept for the reasoning. They describe the code as it was when they were written:

| Plan | State |
|---|---|
| [plans/MULTICAMERA_PLAN.md](plans/MULTICAMERA_PLAN.md) | Requirements, the enabled / silent / disabled model, and the capacity limits of the phone |
| [plans/MULTICAMERA_ARCHITECTURE.md](plans/MULTICAMERA_ARCHITECTURE.md) | How 1 to N cameras were built; mostly shipped |
| [plans/LOCAL_ARCHIVE_PLAN.md](plans/LOCAL_ARCHIVE_PLAN.md) | Keeping history on the viewing phone after Drive purges it; shipped |

Setup guides live next to the code: [`termux/`](../termux/README.md) for the recorder,
[`consumer-app/`](../consumer-app/README.md) for the app.
