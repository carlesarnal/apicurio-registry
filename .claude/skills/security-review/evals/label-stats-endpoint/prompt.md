---
tags: [skill-creator]
max_turns: 40
timeout_seconds: 900
allowed_tools: [Read, Glob, Grep, Skill, Write, Bash]
---

I'm adding a new endpoint GET /apis/registry/v3/search/labels that returns every distinct label key across all artifacts, with how many artifacts use each key. What security problems should I watch out for, and what tests do I need before this can merge? Don't change any code - write your review to review.md.
