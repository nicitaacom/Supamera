# Commit patterns

Write each commit so a reader can tell what changed from the subject and find the reason in the body.

## Choose the boundary

- Keep one decision in one commit. If two changes could be reviewed or reverted independently, split them.
- Keep the implementation, tests, and directly related documentation together. Finish related labels,
  references, and cleanup before committing. A separate guide or release can stand on its own.
- Group repetitive edits by the rule or migration that caused them. Split a large batch by area when
  that makes it easier to review. File count alone does not determine the boundary.
- Order dependent changes so each commit builds and its tests can run. Check the staged version when
  a file contains parts of several changes.

## Write the subject

Use `type: subject` on one line, **12–45 characters including the prefix**.

| Prefix | Use when | Example |
| --- | --- | --- |
| `feat:` | A user gains a new capability | `feat: export results as CSV` |
| `fix:` | Existing behavior gives the wrong result | `fix: keep blank rows on import` |
| `fix(perf):` | Users experience a speed or resource problem | `fix(perf): skip duplicate reads` |
| `upd:` | An existing interaction, default, or label changes | `upd: sort by newest first` |
| `style:` | Only the appearance changes by design | `style: darken inactive tabs` |
| `style(fix):` | A visual defect is corrected | `style(fix): stop tab labels wrapping` |
| `chore:` | Internal maintenance leaves user behavior intact | `chore: rename rowId -> recordId` |
| `chore(fix):` | A development tool or build step was broken | `chore(fix): restore test discovery` |
| `chore(perf):` | Development or build work gets faster | `chore(perf): cache test fixtures` |
| `docs:` | Only documentation or its illustrations change | `docs: explain import limits` |

A new helper inside an existing feature takes the type of the change it supports. Use a feature scope
such as `feat(search):` only if the repository defines it. Stick to the listed types and tags otherwise.

- Name the visible result or concrete internal change. Replace vague phrases like “improve layout”
  with the specific change. Distinguish overlap, overflow, and wrapping.
- Start in lowercase. Preserve exact labels, identifiers, units, and acronyms. Skip the final period,
  commas, and the word “and”. If you need a list, reconsider the boundary.
- For a rename, use `old -> new`. Include the version in a release subject, for example `chore: v.2.4.0`.
- A leading minus means the entire item was removed, as in `-feat: guest checkout`.
  Use `-fix:` only when removing a whole fix. Deleting lines while fixing a bug is still `fix:`.

## Write the body

Leave a blank line after the subject. Describe the change directly, in short lines, without a narrator
or an AI co-author trailer. Use the opening that fits the type.

| Type | Opening |
| --- | --- |
| `fix` | Copy the complete safe error line after `⛔ Error:`. For a symptom without an error, use `📍 Current flow:` and `🎯 Expected flow:` on separate lines. |
| `style` | `👈 BEFORE:` and `👌 AFTER:` describe what a viewer can see. |
| `upd`, `chore` | `👈 prev:` and `👌 current:` explain the change. |
| `feat` | Quote the short request when available and safe. Otherwise state what users can now do. |
| `docs` | Summarize what the reader can learn or do. |

Add only details that will help the next reader.

- Explain a surprising constraint, the rule that prompted a change, or how to reproduce a fault.
  Include before and after measurements for performance work when available. Identify the conditions.
  Distinguish targets from measured results.
- For a move, use one `moved from:` block per file with the old and new paths on successive lines.
- Keep useful search terms from the request as short, exact quotes. Never include secrets, private
  paths, personal details, or raw conversation logs. Summarize sensitive errors safely.
- End with `🔎 ctrl+f:` and a short list of exact identifiers, labels, or phrases from the change,
  one per line. Use terms a maintainer would search for.

If a required manual step cannot be performed as part of the change, put `🚨 TODO` **above** the
opening. Number each step as `where -> action -> how to verify`. Use placeholders for private values.
Leave out automatic steps, routine checks, and pushing.

### Example

```text
fix: keep blank rows on import

📍 Current flow: Import drops empty rows and shifts later row numbers.
🎯 Expected flow: Each source row keeps its original position.

Skip the header once. Cover consecutive empty rows in the import test.

🔎 ctrl+f:
readRows
preservesEmptyRows
```

## Verify the commit

1. Confirm that committing is authorized. Inspect the working tree and the existing index.
   Leave unrelated changes untouched, including work staged by someone else.
2. Stage named paths with `git add -- <path>` or selected hunks with `git add -p -- <path>`.
   Avoid sweeping adds. Exclude secrets, local configuration, and generated output.
3. Run the relevant tests and checks. Inspect visual changes in the affected layouts when possible.
   Record any unverified behavior accurately.
4. Immediately before committing, review `git diff --cached --stat`, `git diff --cached`, and
   `git diff --cached --check`. Read the subject and body against that exact change.
5. After committing, check `git show --stat HEAD` and `git status --short`. Hooks may have changed
   what landed. Resolve unexpected differences before starting the next commit.

Fold obvious corrections into the pending work. For a new decision, make a new commit. Check whether
history has been shared and obtain permission before rewriting existing commits. Correct shared
history with a follow-up or a revert. Pushing requires separate authorization.
