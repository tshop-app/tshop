_Last updated: December 27, 2026_

No account is required to use tShop. We keep aggregate app statistics and information you choose to send us. Infrastructure logs and diagnostic reports may contain personal information.

## 1. Overview and Data Controller

This policy covers the tShop website, API, and Android app (the "Service").

The data controller is:

Anais Betts\
1887 Whitney Mesa Dr #1023\
Henderson NV 89014\
United States

Contact [support@tshop.dev](mailto:support@tshop.dev) with privacy questions or requests.

## 2. Information We Collect and Process

Our download and install-failure analytics do not explicitly store IP addresses, user-agent strings, or user identifiers. Aggregate counts are published on [Stats](/stats).

### 2.1 Download Counts

We count completed APK downloads from tShop, grouped by APK file hash, date, and install/update intent.

### 2.2 Install-Failure Counts

When an installation fails and Privacy Mode is off, the app may submit a failure event. Counts are grouped by app and APK file hash, date, install/update intent, failure reason, tShop version, Android version and SDK level, and device-build information.

### 2.3 Voluntary Crash Reports

After a crash, tShop saves diagnostic information locally and asks whether you want to send it. Reports are uploaded only with your approval. They include errors, stack traces, recent app logs, app version and release channel, device and operating-system information, and timestamps.

We filter diagnostic text for credentials and personal information before storage. The filter can miss information, including IP addresses, URLs, and user-agent strings.

### 2.4 App Suggestions

If you [suggest an app](/suggest), we store its name, URL, description, submission time, and an optional reply email address. A copy may be forwarded to our support mailbox so we can review and respond.

### 2.5 Direct Correspondence

If you email us, we use your email address and message to handle your inquiry.

### 2.6 Hosting and Operational Logs

Cloudflare hosts tShop and processes request metadata, including IP addresses, URLs, and HTTP headers. Sampled request logs and traces are used to operate, secure, and debug the Service. These logs can include IP addresses, user-agent strings, and query-string values.

## 3. Information We Do Not Intentionally Track

Searches and installed-app matching happen on your device. tShop does not upload your search history or installed-app list, or collect advertising or cross-app tracking identifiers.

## 4. Cookies and Privacy Mode

The website does not use advertising or tracking cookies or third-party tracking scripts.

With **Privacy Mode** enabled, newly queued installs and updates download directly from upstream hosts, such as GitHub, and are not counted by tShop. Install-failure reporting is suppressed. Those hosts receive your IP address and request metadata under their own privacy policies.

Already-queued downloads keep their original URL. Catalog and artwork requests still go to tShop, and you can still choose to send a crash report.

## 5. Legal Bases for Processing (EEA and UK)

Where the GDPR or UK GDPR applies, we rely on the following legal bases under Article 6(1):

- **Legitimate Interests (Art. 6(1)(f)):** Operating, securing, and debugging the Service, maintaining aggregate statistics, and preventing abuse.
- **Consent (Art. 6(1)(a)):** Collecting and storing voluntary crash reports you explicitly choose to send, and storing an optional reply email address provided on the app suggestion form. You may withdraw consent at any time by contacting [support@tshop.dev](mailto:support@tshop.dev).
- **Performance of a Requested Action / Pre-Contractual Steps (Art. 6(1)(b)) and Legitimate Interests (Art. 6(1)(f)):** Processing app suggestions and direct support or legal inquiries you initiate.

## 6. Recipients, Subprocessors, and International Transfers

We do not sell, rent, or trade your personal data. Services involved in the processing described above include:

- **Cloudflare, Inc.**, for hosting, storage, email delivery, and operational logging;
- **Upstream publisher hosts**, such as GitHub, when you follow their links or use Privacy Mode;
- **Email providers**, for delivery and storage of suggestion emails or correspondence you initiate; and
- **Public Visitors**, with respect to aggregated download and install-failure counts displayed on `/stats`.

We are based in the United States, and our providers operate internationally. Data may be processed outside your country, subject to applicable transfer safeguards, including Cloudflare's Data Processing Addendum and Standard Contractual Clauses where applicable.

## 7. Data Retention

We retain data only for as long as necessary for the purposes described in this Policy:

| Data Category                                    | Retention Period                                                                                     |
| :----------------------------------------------- | :--------------------------------------------------------------------------------------------------- |
| Aggregated download & install-failure counters   | Retained indefinitely as aggregate public statistics without direct user identifiers                 |
| Voluntary crash reports in the live database     | Removed on the first successful daily cleanup after **30 days** from receipt                         |
| Generated database backups in object storage     | Removed on the first successful daily cleanup after **30 days** from upload                          |
| App suggestions & optional reply email addresses | Retained as long as needed to evaluate the suggestion or until deletion is requested                 |
| Direct email correspondence                      | Retained as long as needed to resolve your inquiry or satisfy legal obligations                      |
| Cloudflare Workers Observability logs & traces   | Retained by Cloudflare in accordance with Cloudflare Workers Observability platform retention limits |

This cleanup does not erase Cloudflare's database recovery history or reports exported for debugging. Contact [support@tshop.dev](mailto:support@tshop.dev) for deletion requests, including exported copies.

## 8. Your Privacy Rights

Depending on your jurisdiction, you may have the right to:

- Request access to, correction of, or deletion of personal data we hold about you;
- Restrict or object to certain processing activities based on legitimate interests;
- Withdraw consent where processing is based on consent (without affecting the lawfulness of prior processing);
- Receive personal data you provided in a portable format where applicable; and
- Lodge a complaint with a competent data protection supervisory authority.

Email [support@tshop.dev](mailto:support@tshop.dev) to exercise these rights. We cannot identify an individual's activity in aggregate counts.

## 9. Children's Privacy

The Service is not directed to children under the age of 13 (or the equivalent minimum age in your jurisdiction), and we do not knowingly collect personal data from children. If you believe a child has submitted personal data to us (for example, via email or the suggestion form), please contact [support@tshop.dev](mailto:support@tshop.dev) so we can promptly delete it.

## 10. Changes to This Privacy Policy

Updates will be published here with a revised "Last updated" date.
