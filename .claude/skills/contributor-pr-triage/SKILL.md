---
name: contributor-pr-triage
description: Fast maintainer-side triage of an external or first-time contributor's pull request against Apicurio Registry's contribution policy - one-open-PR rule, maintainer agreement for features, overlapping PRs, Tried & Rejected list, AI usage policy, tests, DCO, conventional commits, scope creep - ending in a recommended action and a drafted, friendly reply. Use when a maintainer asks to "triage", "screen", "check", "go through" or "look at" a contributor PR or a batch of new PRs, asks whether a PR "follows the rules", "is AI slop", "is a duplicate", or "should be closed", or wants a reply drafted for a contributor. Not for deep code review of a trusted PR - use /review-pr for that.
---

# Contributor PR triage

Maintainer review time is the bottleneck. Triage answers one question cheaply — *is
this PR ready for a real review, and if not, what does the author need to hear?* —
before anyone reads the diff line by line. It is a filter, not a review: stop as soon as
a blocking problem is found, and leave correctness review to `/review-pr`.

Policy sources (read them, they change): `CONTRIBUTING.md` (choosing what to work on,
tests, compatibility, where to target), `AI_POLICY.md`, `.github/PULL_REQUEST_TEMPLATE.md`,
the contributor checklist in `CLAUDE.md`, and `.github/PR_LIFECYCLE.md`. The lifecycle bot
already handles labels, staleness, CI gating and milestones — don't duplicate those.

## Gather (one pass, read-only)

```bash
gh pr view <N> --json number,title,body,author,isDraft,baseRefName,headRefName,files,additions,deletions,commits,labels,closingIssuesReferences,createdAt
gh pr list --author <login> --state open --json number,title,createdAt
gh pr checks <N>
gh pr diff <N> --name-only
gh api repos/Apicurio/apicurio-registry/pulls/<N> --jq .author_association
```

For the linked issue: `gh issue view <I> --json title,labels,assignees,comments`. For
overlaps: `gh pr list --state open --search "<issue number> in:body"` and a keyword search
on the title. For CI, build or performance PRs, read the "Tried & Rejected (with
evidence)" section of discussion #8364:
`gh api graphql -f query='{repository(owner:"Apicurio",name:"apicurio-registry"){discussion(number:8364){body}}}' --jq .data.repository.discussion.body | sed -n '/^## Tried & Rejected/,/^## /p'`.

An `author_association` of `OWNER`/`MEMBER`/`COLLABORATOR` means a committer — the rules apply
more loosely; say so and keep triage brief.

## Checks, in order of how often they decide the outcome

| # | Check | Blocking when |
| --- | --- | --- |
| 1 | **One open PR per contributor** | The author has another non-draft open PR that isn't merged. Maintainers close extras with "one PR at a time" — no exceptions |
| 2 | **Overlapping work** | Another open PR targets the same issue/behaviour and was opened earlier — the later one is closed |
| 3 | **Agreed scope** | A new feature or behaviour change with no maintainer agreement in the linked issue. Bug fixes and known minor issues need none |
| 4 | **Tried & Rejected** | A CI/build/performance optimization already benchmarked and rejected in #8364 (e.g. forkCount tuning, cache splitting) — only relevant to that kind of PR |
| 5 | **Branch** | Targets a maintenance branch without a reason (see CONTRIBUTING "Where to target your PR"), or adds DB upgrade scripts to a maintenance branch |
| 6 | **AI policy** | Strong signs of unreviewed LLM output: hallucinated APIs, flags or system properties; inline fully-qualified names; tests that assert nothing real; a description padded with headings/emojis that doesn't match the diff; unrelated reformatting. Name the concrete evidence — never accuse on vibes |
| 7 | **Tests** | New code paths with no tests, or tests that only check "not null"/"no exception" |
| 8 | **Hygiene** | Missing DCO `Signed-off-by` on any commit; non-conventional commit/PR title; unrelated changes (whitespace, import reordering, drive-by license headers); `@ConfigProperty` change without regenerated `ref-registry-all-configs.adoc` |

Items 1–4 decide whether the PR proceeds at all; 5–8 are usually "changes requested".
Look at the diff only as much as items 6–8 need: file list, test files, and a skim for the
listed LLM tells. One exception is worth the extra minute: scan the diff for **changes to who
may do what or to defaults** — new or changed `@Authorized` levels, role/owner checks, config
`defaultValue`s, behaviour on shared resources such as the `default` group. Don't judge them;
list them under *Suggested reviewer focus* so the reviewer can't miss them. A contributor
rarely flags these, and they are the costliest thing to merge unnoticed.

## Output

```
PR #<N> — <title> (@<author>, <first-time | returning | committer>)
Recommendation: READY FOR REVIEW | CHANGES REQUESTED | CLOSE (<rule>) | NEEDS MAINTAINER DECISION
Blocking:      <numbered findings with evidence: PR/issue numbers, file:line, commit sha>
Non-blocking:  <short list, or "none">
Suggested reviewer focus (if ready): <1–3 risky areas, e.g. storage variants, auth>

Draft reply:
<the comment to post>
```

**The reply** is to a person who volunteered their time, often a first-time contributor.
Thank them once, state the specific problem and the exact fix (link the policy section),
and stop. No lecture, no pile of nits when there's a blocking problem, no emojis. For a
close, explain the rule and what they can do next (e.g. "once #123 is merged, feel free to
reopen this"). For AI-policy concerns, describe the observed problem ("`-Dfoo.timeout` is
not a real property", "this test passes without the fix") rather than labelling the person.

For a batch, triage each PR and finish with a table sorted by recommendation.

## Boundaries

Triage is read-only. Do not post comments, apply labels, request changes, close PRs, or
use lifecycle commands unless the maintainer explicitly asks for that specific action —
then post exactly the reviewed draft. Anything posted is public and attributed to the
maintainer. Don't mention internal or vendor-specific context in drafts; this is an
upstream community project.
