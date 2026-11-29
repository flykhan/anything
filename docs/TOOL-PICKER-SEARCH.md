# Pick files from Anything tools

Use the search field to match the current folder. Tap **This folder** to switch to **All storage**:
shared local storage accessible to Anything. Global matches show the parent path, so two files with
the same name remain separate.

**Filters** includes compatible file type, match case, whole words, file paths, regular expression,
and typo tolerance. Search uses the same query parser as Files. Sort by name, modified date or size.
Use **Filters → Review selected** to remove a picked file without finding its row again.
Changing a query, scope, filter or sort keeps chosen files in the order you selected them.
The picker checks each selected file again before passing it to a tool.

Only the types accepted by the current tool can be returned. Shared search uses readable candidates
from the existing shared-storage index when available; it never starts an index rebuild. Without a
ready, accessible index, it checks a bounded set of shared folders and labels those results limited.
Root-only, hidden, private app folders and cloud providers are not searched. Use **Choose from
Android Files** where the tool supports trusted local Files access. No broad permission is requested.
