---
tags: [skill-creator]
max_turns: 40
timeout_seconds: 900
allowed_tools: [Read, Glob, Grep, Skill, Write, Bash]
---

I want to add an optional `expiresOn` timestamp to the version metadata returned by GET /apis/registry/v3/groups/{groupId}/artifacts/{artifactId}/versions/{versionExpression}, settable on create. Give me the concrete step-by-step plan: which files to edit, which commands to run, and what CI will check. Don't edit any code - write the plan to plan.md.
