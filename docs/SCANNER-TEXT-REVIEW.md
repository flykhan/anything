# Scan text review

1. Add a local scan. Open its page actions, choose **Extract text**, then select English or Bengali. Recognition runs on this device when the offline engine is included.
2. Choose **Show page** to check the cropped, cleaned and rotated page input. Choose **Show text** to return to the same editable transcript and selection. A preview allocation failure does not prevent text review.
3. **Reset text** restores the last accepted recognition without running the engine. **Read again** lets you pick the language again. Confirm before replacing corrections. A failed, canceled, or empty read leaves the previous text intact.
4. **Copy text**, **Save TXT**, and **Use text for a study card** use the edited result. The study draft uses the app's existing excerpt limit. A verified TXT copy leaves the review open. The page image, saved scan copies, and searchable PDF layer do not change. Review edits stay open in the live window and are not part of a saved scan draft.

Host: `bash scripts/test-scan-text-review.sh`, `bash scripts/test-ocr-cancellation.sh`, and `bash scripts/test-scanner-searchable-pdf.sh`.
Android: build the app and existing `DocumentScanProbe` test package. The interactive probe exercises source comparison, text selection, reset and original byte preservation using a synthetic image without saving or changing device files.
