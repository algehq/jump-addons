# Simple Extension

Reference extension add-on for Jump Add-ons. It injects a floating "Jump addon" button into
matching pages; tapping it shows the page title, URL and word count.

Validate and package it locally from the repository root:

```bash
python3 tools/jump_addons.py validate
python3 tools/jump_addons.py build --skip-services \
  --repo-dir /tmp/jump-addons-preview \
  --artifacts-dir /tmp/jump-addons-artifacts
```
