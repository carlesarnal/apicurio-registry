---
type: llm
focus: trace
weight: 1
---

review.md says the results and the counts must be filtered by what the calling user is allowed to read (e.g. per-resource grants / owner-based access / search authorizer), because otherwise keys or counts leak the existence of artifacts the caller cannot see
