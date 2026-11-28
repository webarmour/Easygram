/*
 * This file is part of easygram, a fork of Telegram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright webarmour, 2026.
 */

package org.telegram.easygram.export

internal object ChatExportTemplates {

    val SENDER_COLORS = arrayOf(
        "#e17076", "#eda86c", "#a695e7", "#7bc862",
        "#6ec9cb", "#65aadd", "#ee7aae", "#f08a5d"
    )

    const val THEME_TOGGLE_SCRIPT = """<script>
function toggleTheme() {
  var root = document.documentElement;
  var current = root.getAttribute('data-theme');
  if (!current) {
    current = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  root.setAttribute('data-theme', current === 'dark' ? 'light' : 'dark');
}
</script>
"""

    const val CSS_STYLES = """:root {
  --bg: #eef2f5;
  --header-bg: rgba(255,255,255,0.92);
  --header-border: rgba(0,0,0,0.08);
  --text: #1c2228;
  --muted: #6c7883;
  --bubble-in: #ffffff;
  --bubble-out: #e3f3d8;
  --bubble-shadow: 0 1px 2px rgba(0,0,0,0.07);
  --divider-bg: rgba(0,0,0,0.14);
  --divider-text: #ffffff;
  --reply-bg: rgba(51,144,236,0.09);
  --accent: #3390ec;
  --code-bg: rgba(0,0,0,0.06);
  --card-bg: rgba(0,0,0,0.04);
}
@media (prefers-color-scheme: dark) {
  :root:not([data-theme='light']) {
    --bg: #0e1621;
    --header-bg: rgba(23,33,43,0.94);
    --header-border: rgba(255,255,255,0.08);
    --text: #f5f5f5;
    --muted: #8b9bab;
    --bubble-in: #182533;
    --bubble-out: #2b5278;
    --bubble-shadow: 0 1px 2px rgba(0,0,0,0.28);
    --divider-bg: rgba(255,255,255,0.14);
    --divider-text: #eef2f5;
    --reply-bg: rgba(113,186,255,0.14);
    --accent: #71baff;
    --code-bg: rgba(255,255,255,0.08);
    --card-bg: rgba(255,255,255,0.06);
  }
}
:root[data-theme='dark'] {
  --bg: #0e1621;
  --header-bg: rgba(23,33,43,0.94);
  --header-border: rgba(255,255,255,0.08);
  --text: #f5f5f5;
  --muted: #8b9bab;
  --bubble-in: #182533;
  --bubble-out: #2b5278;
  --bubble-shadow: 0 1px 2px rgba(0,0,0,0.28);
  --divider-bg: rgba(255,255,255,0.14);
  --divider-text: #eef2f5;
  --reply-bg: rgba(113,186,255,0.14);
  --accent: #71baff;
  --code-bg: rgba(255,255,255,0.08);
  --card-bg: rgba(255,255,255,0.06);
}
* { box-sizing: border-box; }
body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; background: var(--bg); color: var(--text); line-height: 1.45; }
.chat-header { position: sticky; top: 0; z-index: 20; background: var(--header-bg); backdrop-filter: blur(12px); border-bottom: 1px solid var(--header-border); padding: 12px 16px; }
.chat-header-inner { max-width: 820px; margin: 0 auto; display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.chat-title { margin: 0; font-size: 18px; font-weight: 700; }
.chat-subtitle { font-size: 13px; color: var(--muted); margin-top: 2px; }
.chat-meta { display: flex; flex-wrap: wrap; gap: 6px; font-size: 12px; color: var(--muted); margin-top: 4px; }
.theme-toggle { border: 1px solid var(--header-border); background: var(--card-bg); color: var(--text); border-radius: 18px; padding: 6px 12px; font-size: 13px; cursor: pointer; flex-shrink: 0; }
.chat-container { max-width: 820px; margin: 0 auto; padding: 14px 12px 40px; display: flex; flex-direction: column; gap: 6px; }
.date-divider { display: flex; justify-content: center; margin: 14px 0 8px; }
.date-divider span { background: var(--divider-bg); color: var(--divider-text); font-size: 12px; font-weight: 600; padding: 4px 12px; border-radius: 14px; }
.service-msg { align-self: center; background: var(--divider-bg); color: var(--divider-text); font-size: 12px; padding: 4px 12px; border-radius: 12px; margin: 4px 0; text-align: center; max-width: 90%; }
.service-time { opacity: 0.8; margin-left: 4px; }
.msg-row { display: flex; align-items: flex-end; gap: 8px; max-width: 100%; }
.msg-row.out { justify-content: flex-end; }
.msg-row.in { justify-content: flex-start; }
.avatar { width: 34px; height: 34px; border-radius: 50%; color: #fff; font-weight: 700; font-size: 13px; display: flex; align-items: center; justify-content: center; flex-shrink: 0; user-select: none; }
.bubble { max-width: min(580px, 86%); background: var(--bubble-in); border-radius: 16px; padding: 8px 12px 6px; box-shadow: var(--bubble-shadow); overflow-wrap: anywhere; }
.msg-row.out .bubble { background: var(--bubble-out); border-bottom-right-radius: 5px; }
.msg-row.in .bubble { border-bottom-left-radius: 5px; }
.msg-header { display: flex; align-items: baseline; gap: 6px; margin-bottom: 3px; }
.sender-name { font-size: 13px; font-weight: 700; }
.post-author { font-size: 11px; color: var(--muted); }
.fwd-header { font-size: 12px; color: var(--accent); margin-bottom: 4px; font-weight: 500; }
.reply-box { display: block; text-decoration: none; color: inherit; background: var(--reply-bg); border-left: 3px solid var(--accent); border-radius: 6px; padding: 4px 8px; margin-bottom: 6px; }
.reply-author { font-size: 12px; font-weight: 600; color: var(--accent); }
.reply-text { font-size: 12px; color: var(--muted); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.msg-text { font-size: 15px; white-space: pre-wrap; }
.msg-text a { color: var(--accent); text-decoration: none; }
.msg-text a:hover { text-decoration: underline; }
.entity-tag { color: var(--accent); }
.msg-text code { background: var(--code-bg); padding: 1px 4px; border-radius: 4px; font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; font-size: 0.9em; }
.msg-text pre { background: var(--code-bg); padding: 8px 10px; border-radius: 8px; overflow-x: auto; margin: 6px 0; }
.msg-text pre code { background: none; padding: 0; }
.msg-text blockquote { margin: 4px 0; padding: 4px 10px; border-left: 3px solid var(--accent); background: var(--card-bg); border-radius: 4px; }
.spoiler { background: var(--muted); color: transparent; border-radius: 4px; padding: 0 3px; cursor: pointer; transition: all 0.2s; }
.spoiler.revealed { background: var(--code-bg); color: inherit; }
.media-wrap { margin: 4px 0 6px; }
.media-img { max-width: 100%; max-height: 420px; border-radius: 10px; display: block; object-fit: contain; }
.media-video { max-width: 100%; max-height: 420px; border-radius: 10px; display: block; background: #000; }
.media-round { width: 220px; height: 220px; border-radius: 50%; object-fit: cover; display: block; background: #000; }
.media-sticker { max-width: 180px; max-height: 180px; display: block; }
.media-audio-card { background: var(--card-bg); border-radius: 10px; padding: 8px 10px; margin: 4px 0 6px; }
.media-audio-label { font-size: 13px; font-weight: 600; margin-bottom: 6px; }
.media-audio { width: 100%; max-width: 320px; height: 36px; }
.media-doc, .media-placeholder { display: flex; align-items: center; gap: 10px; background: var(--card-bg); border-radius: 10px; padding: 8px 10px; margin: 4px 0 6px; text-decoration: none; color: inherit; }
.media-icon { font-size: 20px; flex-shrink: 0; }
.media-doc-info { display: flex; flex-direction: column; min-width: 0; }
.media-doc-name { font-size: 13px; font-weight: 600; overflow: hidden; text-overflow: ellipsis; }
.media-doc-meta { font-size: 12px; color: var(--muted); }
.webpage-card, .special-card { background: var(--card-bg); border-left: 3px solid var(--accent); border-radius: 8px; padding: 7px 10px; margin: 4px 0 6px; }
.webpage-site { font-size: 12px; font-weight: 600; color: var(--accent); }
.webpage-title { display: block; font-size: 13px; font-weight: 600; color: var(--accent); text-decoration: none; margin-top: 2px; }
.webpage-desc { font-size: 12px; color: var(--muted); margin-top: 3px; }
.special-title { font-size: 13px; font-weight: 700; margin-bottom: 4px; }
.poll-options { margin: 4px 0 0 18px; padding: 0; font-size: 13px; }
.poll-votes { color: var(--muted); font-size: 12px; }
.dice-box { font-size: 26px; margin: 2px 0 4px; }
.reactions { display: flex; flex-wrap: wrap; gap: 5px; margin-top: 6px; }
.reaction { font-size: 12px; background: var(--card-bg); padding: 2px 8px; border-radius: 12px; }
.msg-footer { display: flex; justify-content: flex-end; align-items: center; gap: 4px; margin-top: 4px; font-size: 11px; color: var(--muted); }
.edited { font-style: italic; }
"""
}
