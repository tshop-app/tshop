_Last updated: December 15, 2026_

## 1. Overview and Data Controller

This Privacy Policy describes how **tShop** ("we," "us," or "our") collects, processes, retains, and protects information in connection with the tShop website at `https://tshop.dev`, its associated API endpoints, and the tShop Android application (collectively, the "Service").

The data controller responsible for the processing of personal data under applicable data protection laws—including the EU General Data Protection Regulation ("GDPR"), the UK GDPR, and applicable United States privacy laws—is:

Anais Betts\
1887 Whitney Mesa Dr #1023\
Henderson NV 89014\
United States

For all privacy inquiries or requests, contact us at [support@tshop.dev](mailto:support@tshop.dev). Additional provider details are available in our [Impressum](/impressum).

tShop is designed around data minimization. The Service does not require user accounts, does not display advertisements, does not sell or share personal data for cross-context behavioral advertising, and does not embed third-party analytics SDKs, ad trackers, or external font providers.

## 2. Information We Collect and Process

### 2.1 Aggregated APK Download Telemetry

When an Android package (`.apk`) download served from our infrastructure (`/apk/<sha256>.apk` or `/tshop.apk`) completes without HTTP range partial-content requests, our server increments a daily aggregate counter in our analytics database containing solely:

- The SHA-256 cryptographic digest of the downloaded APK file;
- The UTC calendar date (`YYYY-MM-DD`); and
- The download intent (`install`, `update`, or `unknown`).

This dataset does not record IP addresses, user-agent strings, device identifiers, or user identities. Aggregated totals are published publicly on the [Stats](/stats) page. When **Privacy Mode** is enabled in the tShop Android app, APK downloads bypass tShop's servers and are not counted.

### 2.2 Aggregated Install-Failure Telemetry

When an APK installation fails inside the tShop Android app and Privacy Mode is disabled, the client may submit an anonymized failure event (`POST /analytics/install-failure`) that increments a daily aggregate counter containing solely:

- The Android package identifier (`package_name`) and optional APK SHA-256 digest;
- The UTC calendar date and download intent (`install`, `update`, or `unknown`);
- A standardized failure reason code;
- The tShop client version string (when reported by the app); and
- Coarse operating-system compatibility fields: Android OS release string, Android SDK integer level, and a truncated, sanitized device build string.

No IP addresses, user-agents, device serial numbers, advertising identifiers, or successful installation confirmations are recorded in this dataset. Aggregated totals are published publicly on the [Stats](/stats) page.

### 2.3 Voluntary Crash Reports

The tShop Android application does not include an automatic or background crash-reporting SDK. If the application encounters an unhandled crash, it stores diagnostic information locally and presents an explicit opt-in prompt (defaulting focus to **No**). Only if you affirmatively choose to submit a crash report (`POST /api/crash-reports`) do we collect and store:

- Crash category (`flutter`, `dart`, `android`, or `unknown`), error summary, error message, and optional stack trace;
- Optional recent application logcat or diagnostic log lines;
- tShop application version name, version code, package name, release channel, and platform;
- Basic hardware and environment attributes (Android SDK level, device manufacturer, model, board, supported CPU ABIs, and whether the vendor `pservice` installer bridge is present); and
- Timestamps of when the crash occurred and was received.

Before persisting any crash report to our database, our server automatically passes free-form text fields (error summary, error message, stack trace, and logcat output) through an automated redaction filter (`flare-redact`) configured to scrub credentials, authentication tokens, cookies, API keys, and common personal identifiers.

### 2.4 App Suggestions

If you voluntarily submit an application suggestion through the [Suggest an app](/suggest) page (`POST /api/app-suggestions`), we collect and store the information you enter in the form:

- Application name, homepage or repository URL, and description;
- Submission timestamp; and
- Your **reply email address**, only if you choose to provide it (this field is strictly optional).

Where outbound email delivery is enabled, a copy of your submission—including any optional reply email address—is forwarded via Cloudflare Email Sending to [support@tshop.dev](mailto:support@tshop.dev) so we can review the suggestion and, if requested, follow up with you.

### 2.5 Direct Correspondence

If you contact us directly via email (such as [support@tshop.dev](mailto:support@tshop.dev)) for technical support, security disclosures, takedown requests, or privacy inquiries, we process your email address and the contents of your message solely as necessary to evaluate and respond to your communication.

### 2.6 Infrastructure Processing and Cloudflare Workers Observability

The Service is hosted on and delivered through **Cloudflare, Inc.** (including Cloudflare Workers, Cloudflare D1, Cloudflare R2, and Cloudflare Email Sending).

- **Standard Edge & Network Processing:** When your browser or the tShop app connects to `tshop.dev`, Cloudflare terminates TLS and processes transient network metadata—including your IP address, requested URL, HTTP method and headers, user-agent, timestamp, and coarse network/routing metadata—as necessary to route traffic, serve static assets, and protect the Service against denial-of-service attacks and abuse.
- **Cloudflare Workers Observability (Logs and Distributed Traces):** We have **Cloudflare Workers Observability** enabled on our production and staging Worker deployments with a **10% head-based sampling rate** (`head_sampling_rate: 0.1`) for both invocation logs and distributed traces. For approximately 10% of incoming Worker requests, Cloudflare captures operational telemetry—including request URL, HTTP method, response status code, execution duration, internal binding trace spans (such as D1 queries and R2 reads), and runtime or error log events. This telemetry is used strictly for monitoring uptime, diagnosing errors, and maintaining Service performance and security. We do not use Cloudflare Observability data for behavioral profiling, advertising, or cross-site tracking.
- **Static Asset Delivery:** Certain static resources (such as stylesheets, scripts, icons, and the `/app` web preview) are served directly from Cloudflare's edge network without invoking the Worker, subject to Cloudflare's standard CDN processing.

## 3. Information We Do Not Collect

To be explicit, tShop does **not** collect, store, or process:

- User accounts, passwords, or persistent user profiles;
- Advertising IDs, hardware serial numbers, IMEI numbers, or cross-app tracking identifiers;
- Browsing history, search queries, or your list of installed Android applications (the Android `QUERY_ALL_PACKAGES` permission is used strictly locally on your device to match installed apps against the signed catalog and verify signing keys; that list never leaves your device); or
- Third-party analytics cookies, tracking pixels, or external web font requests.

## 4. Cookies, Local Storage, and Privacy Mode

The public tShop website does not set advertising, analytics, or cross-site tracking cookies and does not load third-party tracking scripts. Administrative endpoints (not accessible to general users) are protected separately by Cloudflare Access.

If you enable **Privacy Mode** in the tShop Android app, tShop downloads APKs directly from upstream publisher hosts (such as GitHub) rather than tShop's servers and suppresses both APK download counting and install-failure telemetry. Please note that when fetching directly from upstream hosts, those third-party hosts will receive your IP address and HTTP request metadata under their own privacy policies. Catalog pointers (`pointer.json`), catalog metadata (`catalog.json`), and app artwork remain served from tShop's static hosting.

## 5. Legal Bases for Processing (EEA and UK)

Where the GDPR or UK GDPR applies, we rely on the following legal bases under Article 6(1):

- **Legitimate Interests (Art. 6(1)(f)):** Operating, securing, and debugging the Service; processing transient network metadata and sampled Cloudflare Workers Observability logs and traces; maintaining anonymized aggregate download and install-failure statistics; and preventing abuse.
- **Consent (Art. 6(1)(a)):** Collecting and storing voluntary crash reports you explicitly choose to send, and storing an optional reply email address provided on the app suggestion form. You may withdraw consent at any time by contacting [support@tshop.dev](mailto:support@tshop.dev).
- **Performance of a Requested Action / Pre-Contractual Steps (Art. 6(1)(b)) and Legitimate Interests (Art. 6(1)(f)):** Processing app suggestions and direct support or legal inquiries you initiate.

## 6. Recipients, Subprocessors, and International Transfers

We do not sell, rent, or trade your personal data. We share data only with the following categories of recipients:

- **Cloudflare, Inc.** (United States / global edge network), acting as our hosting, database (D1), object storage (R2), email forwarding (Cloudflare Email Sending), CDN, and Workers Observability subprocessor; and
- **Public Visitors**, solely with respect to non-personal, aggregated download and install-failure counts displayed on `/stats`.

Because the operator is based in the United States and Cloudflare operates a global network, data processed in connection with the Service may be transferred to and processed in the United States and other jurisdictions where Cloudflare maintains infrastructure, subject to appropriate safeguards such as Cloudflare's Data Processing Addendum and Standard Contractual Clauses where applicable.

## 7. Data Retention

We retain data only for as long as necessary for the purposes described in this Policy:

| Data Category                                    | Retention Period                                                                                     |
| :----------------------------------------------- | :--------------------------------------------------------------------------------------------------- |
| Aggregated download & install-failure counters   | Retained indefinitely as anonymous public statistics (no personal data)                              |
| Voluntary crash reports                          | Automatically pruned after **30 days**                                                               |
| Database backups in object storage               | Rotated and automatically pruned after **30 days**                                                   |
| App suggestions & optional reply email addresses | Retained as long as needed to evaluate the suggestion or until deletion is requested                 |
| Direct email correspondence                      | Retained as long as needed to resolve your inquiry or satisfy legal obligations                      |
| Cloudflare Workers Observability logs & traces   | Retained by Cloudflare in accordance with Cloudflare Workers Observability platform retention limits |

## 8. Your Privacy Rights

Depending on your jurisdiction (including under the GDPR, UK GDPR, and applicable US state privacy laws), you may have the right to:

- Request access to, correction of, or deletion of personal data we hold about you;
- Restrict or object to certain processing activities based on legitimate interests;
- Withdraw consent where processing is based on consent (without affecting the lawfulness of prior processing);
- Receive personal data you provided in a portable format where applicable; and
- Lodge a complaint with a competent data protection supervisory authority.

Because our aggregated download and install-failure metrics contain no personal identifiers, we cannot link them to or retrieve them for an individual user. To exercise any right regarding an app suggestion, optional reply email address, voluntary crash report, or direct correspondence, please email [support@tshop.dev](mailto:support@tshop.dev).

## 9. Children's Privacy

The Service is not directed to children under the age of 13 (or the equivalent minimum age in your jurisdiction), and we do not knowingly collect personal data from children. If you believe a child has submitted personal data to us (for example, via email or the suggestion form), please contact [support@tshop.dev](mailto:support@tshop.dev) so we can promptly delete it.

## 10. Changes to This Privacy Policy

We may update this Privacy Policy from time to time to reflect technical, operational, or legal changes. Any updates will be published on this page with a revised "Last updated" date, and material changes will be reflected in our public [GitHub repository](https://github.com/tshop-app/tshop).
