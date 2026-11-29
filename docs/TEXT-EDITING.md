# Edit text without replacing the original

Open a local text file in the viewer and choose **More file actions → Edit text**.
Make changes, tap **Save copy**, and pick a location in Android's local Files or
Downloads picker. The app suggests a distinct name with the original extension.
The source is opened read-only; the app refuses the original or any nonempty
destination instead of truncating it. Unsaved edits get a discard prompt.

The built-in editor supports common plain-text, Markdown, CSV/TSV, HTML/CSS, and
source-code formats up to 256 KiB. UTF-8 and BOM-marked UTF-16 preserve their
encoding, BOM, and consistent line endings. Mixed line endings, binary bytes,
and unsupported encodings are refused rather than silently converted. Editing
HTML or source files does not execute their contents.

Office and PDF files are not editable in this tool. This feature does not modify
entries inside archives: archive editing and backup are handled separately.
The copy picker uses only supported system-local providers; it does not upload
files or add storage permissions.
