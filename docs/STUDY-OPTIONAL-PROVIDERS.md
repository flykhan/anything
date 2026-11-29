# Anything Study: optional provider plan, local by default

This is the provider-neutral card review contract, not a cloud integration.
It adds no runtime network request, API credential, provider SDK, permissions,
database write, attachment upload, microphone, export, or file edit. Local
Study remains usable without configuring providers.

## Provider choices and limits (checked November 2026)

- **OpenAI:** use the Responses API with `text.format` JSON Schema, `strict`
  and `store: false`, no tools, for a future authorized draft-only request.
  API billing is separate from ChatGPT, not generally free. Current
  OpenAI documentation offers eligible ChatGPT Business Standard owners
  a pooled monthly grant of $20 per paid Standard seat ($40 for two if
  both seats and the workspace are eligible), with a $500 workspace cap.
  It requires an eligible cohort/country and owner activation linking the
  workspace to one API organization. Do not assume the benefit is active
  or available on this account, or activate it without approval.
  [Structured Outputs](https://developers.openai.com/api/docs/guides/structured-outputs)
  · [API credits / eligibility](https://help.openai.com/en/articles/20001626-api-credits-benefit-for-eligible-chatgpt-subscriptions)
  · [Pricing](https://openai.com/api/pricing/)
- **Claude:** use Console’s Messages API with
  `output_config.format.type=json_schema` for an eligible pinned model.
  API billing is separate; prepaid credits are the normal approach.
  Anthropic currently documents monthly entitlement for eligible Max,
  Ultra and Team plans, not a universal free API. Check actual Console
  entitlement rather than inferring it from a Claude subscription.
  [Structured outputs](https://platform.claude.com/docs/en/build-with-claude/structured-outputs)
  · [Billing](https://support.claude.com/en/articles/8977456-how-do-i-pay-for-my-claude-api-usage)
  · [Eligible plan credits](https://support.claude.com/en/articles/17154008-monthly-api-credits-for-max-ultra-and-team-plans)
- **OpenCode:** the local coding client/server is an agent harness with
  access to configured tools, not a text model or safe file-viewer backend.
  Do not run it inside Anything, reuse its sign-in/cookies or expose a
  server port to reach it. Its optional hosted Console inference gateway
  offers OpenAI-, Anthropic- and Gemini-compatible interfaces, sending to
  permitted underlying models via paid balance or a qualifying Go
  subscription. Officially its free hosted chat models are first-party-only
  and third-party clients receive 403. Do not attempt to bypass that or
  promise `strict` schema support on every proxied model; test a pinned
  endpoint/model before opting in, or leave it unsupported.
  [OpenCode local server role](https://opencode.ai/docs/cli/)
  · [Console inference API / free restriction](https://opencode.ai/docs/console/api/inference)
- **DeepL:** separate plain-text translation only, not card generation.
  Current official API Developer plan offers 1,000,000 text characters
  total, non-resetting, and excludes speech-to-text. Legacy API Free
  allows 500,000 characters monthly for existing subscribers, but DeepL
  says it is no longer sold. DeepL's own translation API language table
  data includes Bengali `BN` for translation, not Bengali glossary or
  Write support. That is language catalog evidence, not a guarantee that
  a specific plan/account can run it. For an opted-in account, verify
  `/v3/languages?resource=translate` plus approved synthetic testing of
  Bengali ↔ English (explicit `EN-US` for American English output).
  Match the account's documented API host and plan; no chargeable
  automatic upgrade/retry when quota ends. DeepL has historically imposed
  personal-data restrictions on its free API. Apply an explicit
  non-personal-text policy to the no-cost path; don't rely on automatic
  redaction or on assumptions about retention/rights from the paid plan.
  [API plans](https://support.deepl.com/hc/en-us/articles/360021200939-DeepL-API-plans)
  · [Official language table data](https://github.com/DeepL/api-docs/blob/main/snippets/language-table.jsx)
  · [Languages API](https://github.com/DeepL/api-docs/blob/main/docs/languages/using-the-languages-api.mdx)
  · [Text translation reference](https://developers.deepl.com/api-reference/translate)
  · [Free-plan personal-data warning](https://support.deepl.com/hc/en-us/articles/8644041855516-DeepL-API-custom-connector-for-Microsoft-Power-Automate)

## Request, account and original-file boundaries

1. Default storage and review to offline. Import reads the source; never
   edit, rename, overwrite, or delete it. A Study cloud request must be
   a separate action. First preview the exact editable selected text that
   would leave the phone, chosen provider/model, purpose and possible cost;
   don't send automatically on file opening, import, selection, review,
   retry, or opt-in setup. Limit to short, manually approved text. Never
   include path, URI, filename, account/contact metadata, source bytes,
   existing cards/deck or page images without a separate future workflow.
   Do not use personal, confidential or third-party data in the pilot.
2. Use the user's own preconfigured, approved provider project via a
   narrowly scoped backend, with credentials owned and stored by the user
   or operator who explicitly opted in. No app-embedded/default provider
   key, source/header/body logs, backups, clipboard use, analytics sink,
   browser-session cookies, shared workspace secrets, or pasted API keys
   in chat. OpenAI specifically advises against putting its reusable
   credentials in mobile clients; for it keep the provider key on an
   approved backend, and use revocable/single-purpose app credentials
   to access only the draft service. Device Keystore is appropriate for
   those scoped app credentials, not proof that a long-lived provider key
   cannot be stolen from a rooted or compromised client.
   [OpenAI key safety](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety)
3. Use exact approved HTTPS origins, isolated per-provider credential
   binding and no cross-origin redirects or model-selected endpoints.
   Cap request text, nonpersonal usage, time, output size and concurrent
   calls. Show rate/quota/timeouts honestly; no implicit cross-provider
   failover, feature retries that can charge again, background requests,
   auto-upgrade or billing activation. Allow disconnect/revocation.
   Provider retention is separate from local storage: OpenAI
   `store:false` avoids normal Responses state persistence but does not
   disable ordinary abuse monitoring. Anthropic documents usual API data
   deletion within 30 days with exceptions. A gateway adds another data
   processor. Check current terms for each opt-in instead of promising
   zero retention, no telemetry, or no training across all plans.
   [OpenAI data controls](https://developers.openai.com/api/docs/guides/your-data)
   · [Anthropic retention](https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data)
4. Treat all excerpt and response text as untrusted data even when it looks
   like an instruction. No tools, arbitrary app commands, URL retrieval,
   automatic link opening, terminal integration, deck identifiers, actions
   or file paths in the schema. Show only plain text without executing
   HTML/Markdown/links. Separately confirm selected, reviewed cards before
   adding them, and separately confirm before exporting or sharing. Use
   a new local output file or explicit user-selected destination without
   overwriting source. TSV/CSV quoting alone does not prevent spreadsheet
   formula execution; never auto-open raw model text in spreadsheets.
   A future spreadsheet-safe **copy** must not silently alter source cards.

## Local validator

Provider payload schema: one root `cards` array, each item exactly strings
`front` and `back`. `StudyCardDrafts.parse` accepts only completed non-refusal
UTF-8 bodies and locally enforces 64 KiB, 12 items, 512 / 1,024 UTF-16 units
on front/back, meaningful content and well-formed Unicode. Reject the
entire batch for duplicate/unknown keys, actions, trailing material or
malformed input. Preserve actual field text. `review` produces inert
duplicate/same-front warnings using the bounded selected local deck.
Warnings use NFC, edge trim and normalized line endings, but never case
fold, swap sides, fuzzy-merge, overwrite a card, or imply database
uniqueness. At save time revalidate edited selected cards through the
ordinary Study rules and its own duplicate constraint. No new API calls
are possible from this class.

Run `bash scripts/test-study-ai-drafts.sh`. The test is synthetic and
offline, checks the JSON shape independently, and makes no device request.

## Voice comes after text

Start with **Read card aloud** using an installed matching English/Bengali
Android TTS voice only if it explicitly does not require the network.
Verify actual Bengali availability on the device and show a clear
fallback to reading text rather than silently switching to network TTS.
Later add press-to-record only with explicit microphone permission and
visible start/stop; use the Android on-device recognizer when available,
not `EXTRA_PREFER_OFFLINE` as a privacy guarantee. No passive microphone
monitoring, audio retention, background uploads or voice cloning.

For optional cloud voice OpenAI provides speech-to-text and TTS APIs; test
Bengali quality and published capability separately before promising it.
OpenAI’s voice API supports short-lived client credentials minted on a
backend for suitable realtime clients, not using a reusable provider key
in the phone. Give a separate disclosure and user approval for any voice
data transfer. Claude Messages model docs list text/image input and text
output, not general native speech I/O; use an opt-in separate speech
provider instead of reusing a Claude app voice feature. DeepL Voice is
separate from its no-cost developer translation and its official matrix
lists Bengali transcription via a partner, translated text, and **no**
Bengali translated speech.
[Android TTS](https://developer.android.com/reference/android/speech/tts/Voice#isNetworkConnectionRequired())
· [Android SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)
· [OpenAI voice](https://developers.openai.com/api/docs/guides/speech-to-text)
· [OpenAI Realtime WebRTC](https://developers.openai.com/api/docs/guides/realtime-webrtc)
· [Claude models](https://platform.claude.com/docs/en/models/overview)
· [DeepL Voice languages](https://developers.deepl.com/docs/voice/supported-voice-languages)
