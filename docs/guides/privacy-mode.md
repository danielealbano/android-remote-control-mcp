# Privacy Mode

Privacy Mode detects personal data, such as emails, card numbers and IBANs, credentials, phone numbers, national IDs, addresses and names, in everything the tools return, the screen, notifications, the clipboard and files included, and hides it before it leaves the phone for the AI provider. Detection runs entirely on the phone, combining fast rule-based checks of checksums, formats and the context of each field with a local named-entity model, and it is a best-effort mitigation that reduces exposure without being able to guarantee that nothing personal gets through.

Each value it detects is either pseudonymized with a placeholder that stays the same across screens, such as `EMAIL#a1b2c`, so the model can still refer to it and the tools put the real value back when the model uses the placeholder in a call, or redacted entirely, and the categories to protect, the choice between the two treatments and the format of the placeholders are all settings.

## What it covers

The contacts tools are covered, with names, phone numbers, email addresses and postal addresses replaced by their category without the model and notes and other free text going through detection, while event dates such as birthdays and contact photos are returned unchanged, and a contacts search finds the same contacts as with Privacy Mode off, so it can confirm a value that is hidden. The calls tools are covered the same way for phone numbers and contact names, while the SIM names, the carriers and the number of the phone itself are returned unchanged. The calendar tools are covered as well, where titles, descriptions and locations go through detection, so only the personal data it finds, such as names, email addresses, phone numbers and addresses, is replaced while the rest stays readable, and the names and email addresses of guests are replaced by their category, while event times, repeat rules and calendar colors are returned unchanged and a calendar search finds the same events as with Privacy Mode off, so it can confirm a value that is hidden, and the [contacts](../tools/contacts.md#privacy-mode), [calls](../tools/calls.md#privacy-mode) and [calendar](../tools/calendar.md#privacy-mode) references describe each field.

The [SMS tools and incoming events](../tools/sms.md#incoming-events-and-privacy) protect numbers as phone fields and contact names as in calls. Message bodies go through text detection after any parts are joined. Listing omits bodies. Filtering by number can still confirm a match. With Privacy Mode on, the tools refuse unresolved placeholders, including in recipients and outgoing text. If Privacy Mode is unavailable, the affected read fails and an incoming event is dropped. Verification codes may still be visible, so only forward SMS to a trusted endpoint.

The shell tools are not covered, so commands and their output pass through unchanged, and when Privacy Mode is off nothing is detected or hidden anywhere, while placeholders the model already holds from earlier still turn back into their real values in tool arguments.

## Measured detection rates

The share of personal data items that the full pipeline detects in each category, measured with the effectiveness benchmark of the repository, `make privacy-benchmark`, on realistic content shaped like app screens in 8 languages, is shown below, and real results vary with the content and the language.

```mermaid
xychart-beta horizontal
    title "Personal data detected, by category (%)"
    x-axis ["Emails 100.0%", "National IDs 93.0%", "Credentials 90.9%", "Phone numbers 84.4%", "Addresses 77.9%", "Cards and IBANs 75.3%", "Names 0.8%"]
    y-axis "Detected (%)" 0 --> 100
    bar [100.0, 93.0, 90.9, 84.4, 77.9, 75.3, 0.8]
```

Names are the weak spot of the model on the phone, which recognizes common Western names far better than the globally diverse names of the benchmark, and a fine-tuned model that detects names better is planned.

## The model

The model is the [Ai4Privacy multilingual anonymiser](https://huggingface.co/ai4privacy/llama-ai4privacy-multilingual-categorical-anonymiser-openpii), released under the MIT license and built with Llama, which the app downloads once, about 150 MB, when you first turn Privacy Mode on, directly from a pinned revision on Hugging Face, and verifies against its checksum on the phone. When Privacy Mode is on and the model is not ready, Privacy Mode is unavailable, and the tools that need the model for free text return an error and no data instead of returning it unprotected.

## Turning it on

Tap Set up Privacy Mode on the Privacy Mode card of the Server screen, shown while the mode is off, or turn on Enable Privacy Mode in Settings, Privacy and confirm the one-time download, after which the model warms up and a short benchmark on the phone measures the expected overhead for each screen and shows it on the same settings screen, where you also choose the categories, the treatment and the placeholder format.
