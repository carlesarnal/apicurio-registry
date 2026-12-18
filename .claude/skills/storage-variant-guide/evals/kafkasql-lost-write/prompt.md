---
tags: [skill-creator]
max_turns: 40
timeout_seconds: 900
allowed_tools: [Read, Glob, Grep, Skill, Write, Bash]
---

Users report that on a KafkaSQL-backed registry, artifact owner changes made through PUT .../artifacts/{artifactId}/owner are lost after the registry restarts, while the same thing works fine on PostgreSQL. Where would you look, and how would you prove a fix works on every storage variant? Don't edit any code - write your analysis to analysis.md.
