import {
  APP_SUGGESTION_MAX_DESCRIPTION_CHARS,
  APP_SUGGESTION_MAX_EMAIL_CHARS,
  APP_SUGGESTION_MAX_NAME_CHARS,
  APP_SUGGESTION_MAX_URL_CHARS,
  APP_SUGGESTION_PATH,
  isValidAppSuggestionReplyEmail,
} from "@tshop/shared/admin-api";
import type { SubmitAppSuggestionRequest } from "@tshop/shared/admin-api";
import { fbs, fbt } from "fbtee";
import { useState } from "react";
import type { FormEvent, ReactNode } from "react";
import { SitePageShell } from "../site-ui/SiteChrome";
import { SITE_LINKS } from "../site-ui/siteConfig";

const FAQ_CRITERIA_HREF = `${SITE_LINKS.faq}#what-criteria-does-an-app-have-to-meet-in-order-to-be-included-in-tshop`;
const SUPPORT_EMAIL = "support@tshop.dev";

function getEligibilityRequirements(): ReadonlyArray<EligibilityRequirement> {
  return [
    {
      id: "license",
      title: (
        <fbt desc="Title of the first eligibility rule on the Suggest an app page. LICENSE is the conventional filename for open-source license text.">
          Must have an open LICENSE file
        </fbt>
      ),
      detail: (
        <fbt desc="Explanation of the LICENSE-file eligibility rule. 'All Rights Reserved' is a legal phrase. GitHub is a brand. Landing-page listing means a catalog entry that links out instead of rehosting the APK.">
          The repository needs a LICENSE file (or similar terms) allowing
          binaries to be redistributed. A GitHub repo without a license is
          legally &quot;All Rights Reserved&quot; - though if an author asks us
          not to rehost binaries, we can still create a landing-page listing
          that links to their site.
        </fbt>
      ),
    },
    {
      id: "no-patched-commercial",
      title: (
        <fbt desc="Title of the eligibility rule forbidding patched commercial software">
          No patched commercial software
        </fbt>
      ),
      detail: (
        <fbt desc="Explanation that modified commercial apps cannot be listed. GameHub Lite is an example product name and should stay recognizable.">
          Modified or patched versions of commercial software (like GameHub
          Lite) don&apos;t have a redistributable license, so we can&apos;t
          include them.
        </fbt>
      ),
    },
    {
      id: "no-commercial-ip-name",
      title: (
        <fbt desc="Title of the eligibility rule forbidding commercial intellectual-property names as the app title">
          No commercial IP as the app name
        </fbt>
      ),
      detail: (
        <fbt desc="Explanation that an app cannot be named after a commercial IP. 'Zelda Minish Cap Recomp' is an example of a disallowed name. 'for &lt;NAME&gt;' is a permitted naming pattern such as 'Emulator for Zelda'.">
          The app name can&apos;t match a popular commercial IP (&quot;Zelda
          Minish Cap Recomp&quot; for example) Apps that have &quot;for
          &lt;NAME&gt;&quot; are allowed.
        </fbt>
      ),
    },
  ];
}

export interface SuggestAppPageViewProps {
  initialSubmitted?: boolean;
}

type FormStatus = "idle" | "submitting" | "success" | "error";

interface SubmittedSummary {
  appName: string;
  homepageUrl: string;
  replyEmail: string | null;
}

interface EligibilityRequirement {
  id: string;
  title: ReactNode;
  detail: ReactNode;
}

interface ApiErrorPayload {
  message?: unknown;
}

/**
 * Public "Suggest a new app" page view (`/suggest`).
 * Pairs a simple, account-free submission form with a summary of the
 * legal and compatibility criteria from the FAQ.
 */
export function SuggestAppPageView({
  initialSubmitted = false,
}: SuggestAppPageViewProps) {
  const [appName, setAppName] = useState("");
  const [homepageUrl, setHomepageUrl] = useState("");
  const [whatsCool, setWhatsCool] = useState("");
  const [replyEmail, setReplyEmail] = useState("");
  const [honeypot, setHoneypot] = useState("");
  const [status, setStatus] = useState<FormStatus>(
    initialSubmitted ? "success" : "idle",
  );
  const [errorMessage, setErrorMessage] = useState<string | null>(null);
  const [submittedSummary, setSubmittedSummary] =
    useState<SubmittedSummary | null>(null);

  async function handleSubmit(
    event: FormEvent<HTMLFormElement>,
  ): Promise<void> {
    event.preventDefault();
    if (status === "submitting") {
      return;
    }

    const validationError = validateClientFields(
      appName,
      homepageUrl,
      whatsCool,
      replyEmail,
    );
    if (validationError !== null) {
      setErrorMessage(validationError);
      setStatus("error");
      return;
    }

    const trimmedName = appName.trim();
    const trimmedUrl = homepageUrl.trim();
    const trimmedCool = whatsCool.trim();
    const trimmedReplyEmail = replyEmail.trim();

    setStatus("submitting");
    setErrorMessage(null);

    const payload: SubmitAppSuggestionRequest = {
      appName: trimmedName,
      homepageUrl: trimmedUrl,
      whatsCool: trimmedCool,
    };
    if (trimmedReplyEmail.length > 0) {
      payload.replyEmail = trimmedReplyEmail;
    }
    if (honeypot.length > 0) {
      payload.website = honeypot;
    }

    try {
      const response = await fetch(APP_SUGGESTION_PATH, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Accept: "application/json",
        },
        body: JSON.stringify(payload),
      });

      if (!response.ok) {
        const message = await readApiErrorMessage(response);
        setErrorMessage(message);
        setStatus("error");
        return;
      }

      setSubmittedSummary({
        appName: trimmedName,
        homepageUrl: trimmedUrl,
        replyEmail: trimmedReplyEmail.length > 0 ? trimmedReplyEmail : null,
      });
      setAppName("");
      setHomepageUrl("");
      setWhatsCool("");
      setReplyEmail("");
      setHoneypot("");
      setStatus("success");
    } catch {
      setErrorMessage(
        String(
          fbt(
            "Couldn't reach the server. Please check your connection and try again.",
            "Error shown on the Suggest an app form when the network request to submit the suggestion fails",
          ),
        ),
      );
      setStatus("error");
    }
  }

  function handleReset(): void {
    setSubmittedSummary(null);
    setErrorMessage(null);
    setStatus("idle");
  }

  const isSubmitting = status === "submitting";

  return (
    <SitePageShell
      activePage="suggest"
      className="ts-suggest"
      title={
        <fbt desc="Hero title of the public Suggest an app page">
          Suggest a new app
        </fbt>
      }
      subtitle={
        <fbt desc="Hero subtitle of the Suggest an app page inviting visitors to recommend emulators, launchers, homebrew games, or handheld utilities">
          Know an awesome emulator, launcher, homebrew game, or Android handheld
          utility? Tell us about it.
        </fbt>
      }
      headerActions={
        <a className="ts-subhero__action" href={SITE_LINKS.faq}>
          <fbt desc="Hero action link on the Suggest an app page pointing to the FAQ. Keep the trailing arrow as a visual cue that the link goes to another page.">
            Read the FAQ →
          </fbt>
        </a>
      }
    >
      <div className="ts-suggest__layout">
        <section
          className="ts-card ts-suggest__form-card"
          aria-label={fbs(
            "App suggestion form",
            "Accessibility label for the public form used to suggest a new app for the tShop catalog",
          )}
        >
          {status === "success" ? (
            <SubmissionSuccessCard
              summary={submittedSummary}
              onSuggestAnother={handleReset}
            />
          ) : (
            <form
              className="ts-suggest__form"
              action={APP_SUGGESTION_PATH}
              method="post"
              onSubmit={(event) => {
                void handleSubmit(event);
              }}
              noValidate
            >
              <div className="ts-suggest__form-head">
                <span className="ts-kicker">
                  <fbt desc="Kicker above the Suggest an app form heading">
                    App submission
                  </fbt>
                </span>
                <h2 className="ts-suggest__heading">
                  <fbt desc="Heading of the Suggest an app form asking the visitor to describe the app they want added to the tShop catalog">
                    Tell us about the app
                  </fbt>
                </h2>
                <p className="ts-suggest__intro">
                  <fbt desc="Intro copy under the Suggest an app form heading. Keep 'tShop' unchanged. Emphasizes that catalog additions are reviewed by hand, not automated.">
                    Drop the basics below and we&apos;ll take a look. Every app
                    in tShop is reviewed and added by hand.
                  </fbt>
                </p>
              </div>

              <div className="ts-suggest__field">
                <label className="ts-suggest__label" htmlFor="ts-suggest-name">
                  <fbt desc="Label for the required app name field on the Suggest an app form. The asterisk is a required-field marker.">
                    App name <span className="ts-suggest__req">*</span>
                  </fbt>
                </label>
                <input
                  id="ts-suggest-name"
                  name="appName"
                  type="text"
                  className="ts-suggest__input"
                  placeholder={fbs(
                    "e.g. Dusklight, Winlator, Ship of Harkinian",
                    "Placeholder examples for the app name field. Dusklight, Winlator, and Ship of Harkinian are proper app names and must not be translated.",
                  )}
                  maxLength={APP_SUGGESTION_MAX_NAME_CHARS}
                  required
                  disabled={isSubmitting}
                  value={appName}
                  onChange={(event) => setAppName(event.target.value)}
                />
              </div>

              <div className="ts-suggest__field">
                <label
                  className="ts-suggest__label"
                  htmlFor="ts-suggest-homepage"
                >
                  <fbt desc="Label for the required homepage or repository URL field on the Suggest an app form. The asterisk is a required-field marker.">
                    Homepage or repository URL{" "}
                    <span className="ts-suggest__req">*</span>
                  </fbt>
                </label>
                <input
                  id="ts-suggest-homepage"
                  name="homepageUrl"
                  type="url"
                  className="ts-suggest__input"
                  placeholder={fbs(
                    "https://github.com/owner/project",
                    "Placeholder example URL for the homepage field. Keep this as a realistic GitHub URL example; do not localize the host or path.",
                  )}
                  maxLength={APP_SUGGESTION_MAX_URL_CHARS}
                  required
                  disabled={isSubmitting}
                  aria-describedby="ts-suggest-homepage-hint"
                  value={homepageUrl}
                  onChange={(event) => setHomepageUrl(event.target.value)}
                />
                <p id="ts-suggest-homepage-hint" className="ts-suggest__hint">
                  <fbt desc="Hint under the homepage URL field. GitHub, GitLab, and Codeberg are brand names and should not be translated.">
                    Link to the GitHub, GitLab, Codeberg, or official project
                    page.
                  </fbt>
                </p>
              </div>

              <div className="ts-suggest__field">
                <div className="ts-suggest__label-row">
                  <label
                    className="ts-suggest__label"
                    htmlFor="ts-suggest-cool"
                  >
                    <fbt desc="Label for the required free-text field describing why the suggested app is interesting. The asterisk is a required-field marker.">
                      What&apos;s cool about this app?{" "}
                      <span className="ts-suggest__req">*</span>
                    </fbt>
                  </label>
                  <span className="ts-suggest__counter" aria-live="polite">
                    <fbt desc="Live character counter for the 'what's cool' description field. {usedCount} is characters typed so far; {maxCount} is the maximum allowed.">
                      <fbt:param name="usedCount">{whatsCool.length}</fbt:param>
                      {" / "}
                      <fbt:param name="maxCount">
                        {APP_SUGGESTION_MAX_DESCRIPTION_CHARS}
                      </fbt:param>
                    </fbt>
                  </span>
                </div>
                <textarea
                  id="ts-suggest-cool"
                  name="whatsCool"
                  className="ts-suggest__textarea"
                  rows={5}
                  placeholder={fbs(
                    "What does it do, and why is it great on an Android handheld? Controller support, standout features, or anything else we should know.",
                    "Placeholder prompting the visitor to describe the suggested app's appeal on an Android gaming handheld",
                  )}
                  maxLength={APP_SUGGESTION_MAX_DESCRIPTION_CHARS}
                  required
                  disabled={isSubmitting}
                  value={whatsCool}
                  onChange={(event) => setWhatsCool(event.target.value)}
                />
              </div>

              <div className="ts-suggest__field">
                <label
                  className="ts-suggest__label"
                  htmlFor="ts-suggest-reply-email"
                >
                  <fbt desc="Label for the optional reply-email field. The '(optional)' marker must remain clearly optional.">
                    Reply email{" "}
                    <span className="ts-suggest__opt">(optional)</span>
                  </fbt>
                </label>
                <input
                  id="ts-suggest-reply-email"
                  name="replyEmail"
                  type="email"
                  inputMode="email"
                  autoComplete="email"
                  className="ts-suggest__input"
                  placeholder={fbs(
                    "you@example.com",
                    "Placeholder example email address for the optional reply-email field. Keep as a generic example address.",
                  )}
                  maxLength={APP_SUGGESTION_MAX_EMAIL_CHARS}
                  disabled={isSubmitting}
                  aria-describedby="ts-suggest-reply-email-hint"
                  value={replyEmail}
                  onChange={(event) => setReplyEmail(event.target.value)}
                />
                <p
                  id="ts-suggest-reply-email-hint"
                  className="ts-suggest__hint"
                >
                  <fbt desc="Hint under the optional reply-email field explaining that tShop will only email if there is an update on the suggestion">
                    Leave an address if you&apos;d like to hear back about your
                    suggestion.
                  </fbt>
                </p>
              </div>

              <div className="ts-suggest__hp" aria-hidden="true">
                <label htmlFor="ts-suggest-website">
                  <fbt desc="Hidden honeypot field label on the Suggest an app form. Not shown to legitimate users; keep short.">
                    Website
                  </fbt>
                </label>
                <input
                  id="ts-suggest-website"
                  name="website"
                  type="text"
                  tabIndex={-1}
                  autoComplete="off"
                  value={honeypot}
                  onChange={(event) => setHoneypot(event.target.value)}
                />
              </div>

              {errorMessage !== null ? (
                <div className="ts-suggest__alert" role="alert">
                  {errorMessage}
                </div>
              ) : null}

              <div className="ts-suggest__actions">
                <button
                  type="submit"
                  className="ts-suggest__submit"
                  disabled={isSubmitting}
                >
                  {isSubmitting ? (
                    <fbt desc="Submit button label on the Suggest an app form while the request is in flight. Keep the ellipsis as an in-progress indicator.">
                      Sending suggestion…
                    </fbt>
                  ) : (
                    <fbt desc="Submit button label on the Suggest an app form in the idle state">
                      Suggest this app
                    </fbt>
                  )}
                </button>
                <span className="ts-suggest__footnote">
                  <fbt desc="Footnote under the Suggest an app submit button emphasizing that visitors do not need an account">
                    No account required.
                  </fbt>
                </span>
              </div>
            </form>
          )}
        </section>

        <aside className="ts-suggest__aside">
          <EligibilityCard />
        </aside>
      </div>
    </SitePageShell>
  );
}

function EligibilityCard() {
  return (
    <section
      className="ts-card ts-suggest__criteria"
      aria-labelledby="ts-suggest-criteria-heading"
    >
      <span className="ts-kicker">
        <fbt desc="Kicker above the eligibility checklist on the Suggest an app page">
          Before you suggest
        </fbt>
      </span>
      <h2 id="ts-suggest-criteria-heading" className="ts-suggest__criteria-h">
        <fbt desc="Heading of the eligibility checklist on the Suggest an app page">
          Eligibility requirements
        </fbt>
      </h2>
      <p className="ts-suggest__criteria-intro">
        <fbt desc="Intro to the eligibility checklist. Keep 'tShop' unchanged.">
          There aren&apos;t many requirements to be included in tShop, but a few
          are important for legal and compatibility reasons:
        </fbt>
      </p>

      <ul className="ts-suggest__criteria-list">
        {getEligibilityRequirements().map((item) => (
          <li key={item.id} className="ts-suggest__criteria-item">
            <strong className="ts-suggest__criteria-title">{item.title}</strong>
            <p className="ts-suggest__criteria-detail">{item.detail}</p>
          </li>
        ))}
      </ul>

      <div className="ts-suggest__criteria-footer">
        <a className="ts-inline-link" href={FAQ_CRITERIA_HREF}>
          <fbt desc="Link from the eligibility checklist to the matching FAQ section. Keep the trailing arrow as a visual cue that the link goes to another page.">
            Read the full criteria in the FAQ →
          </fbt>
        </a>
        <p className="ts-suggest__author-note">
          <fbt desc="Note for app authors on the Suggest an app page. {supportEmail} is the support@tshop.dev mailto link and must remain the actual address.">
            Are you an app author with questions or a takedown request? Email{" "}
            <fbt:param name="supportEmail">
              <a
                className="ts-suggest__mail-link"
                href={`mailto:${SUPPORT_EMAIL}`}
              >
                {SUPPORT_EMAIL}
              </a>
            </fbt:param>
            .
          </fbt>
        </p>
      </div>
    </section>
  );
}

function SubmissionSuccessCard({
  summary,
  onSuggestAnother,
}: {
  summary: SubmittedSummary | null;
  onSuggestAnother: () => void;
}) {
  return (
    <div className="ts-suggest__success" role="status">
      <span className="ts-suggest__success-badge" aria-hidden="true">
        <CheckIcon />
      </span>
      <h2 className="ts-suggest__heading">
        <fbt desc="Success heading after an app suggestion is submitted">
          Thanks for the suggestion!
        </fbt>
      </h2>
      <p className="ts-suggest__success-copy">
        {summary !== null ? (
          <>
            <fbt desc="Success body after submitting an app suggestion. {appName} is the submitted app name (do not translate). {homepageUrl} is the homepage or repository URL the user provided (do not translate). Keep 'tShop' unchanged.">
              We&apos;ve received your suggestion for{" "}
              <fbt:param name="appName">
                <strong>{summary.appName}</strong>
              </fbt:param>
              . We&apos;ll check out{" "}
              <fbt:param name="homepageUrl">
                <span className="ts-mono">{summary.homepageUrl}</span>
              </fbt:param>{" "}
              and review it against the tShop eligibility criteria.
            </fbt>
            {summary.replyEmail !== null ? (
              <>
                {" "}
                <fbt desc="Extra success sentence when the visitor left a reply email. {replyEmail} is the address they typed and must not be translated.">
                  We&apos;ll reply to{" "}
                  <fbt:param name="replyEmail">
                    <span className="ts-mono">{summary.replyEmail}</span>
                  </fbt:param>{" "}
                  if we have an update.
                </fbt>
              </>
            ) : null}
          </>
        ) : (
          <fbt desc="Generic success body after submitting an app suggestion when the submitted summary is unavailable. Keep 'tShop' unchanged.">
            We&apos;ve received your suggestion and will review it against the
            tShop eligibility criteria.
          </fbt>
        )}
      </p>
      <div className="ts-suggest__success-actions">
        <button
          type="button"
          className="ts-suggest__submit"
          onClick={onSuggestAnother}
        >
          <fbt desc="Button on the success state that resets the Suggest an app form so the visitor can submit another app">
            Suggest another app
          </fbt>
        </button>
        <a className="ts-suggest__secondary-link" href={SITE_LINKS.faq}>
          <fbt desc="Secondary link on the suggestion success state returning to the FAQ">
            Back to FAQ
          </fbt>
        </a>
      </div>
    </div>
  );
}

function CheckIcon() {
  return (
    <svg viewBox="0 0 20 20" width="22" height="22" aria-hidden="true">
      <path
        d="m4.5 10.5 3.6 3.6 7.4-7.8"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.4"
        strokeLinecap="round"
        strokeLinejoin="round"
      />
    </svg>
  );
}

function validateClientFields(
  appName: string,
  homepageUrl: string,
  whatsCool: string,
  replyEmail: string,
): string | null {
  const trimmedName = appName.trim();
  if (trimmedName.length === 0) {
    return String(
      fbt(
        "Please enter the app's name.",
        "Validation error on the Suggest an app form when the app name field is empty",
      ),
    );
  }
  if (trimmedName.length > APP_SUGGESTION_MAX_NAME_CHARS) {
    return String(
      fbt(
        "App name must be " +
          fbt.param("maxChars", String(APP_SUGGESTION_MAX_NAME_CHARS)) +
          " characters or fewer.",
        "Validation error when the suggested app name exceeds the maximum length. {maxChars} is the numeric character limit.",
      ),
    );
  }

  const trimmedUrl = homepageUrl.trim();
  if (trimmedUrl.length === 0) {
    return String(
      fbt(
        "Please enter the app's homepage or repository URL.",
        "Validation error on the Suggest an app form when the homepage URL field is empty",
      ),
    );
  }
  if (trimmedUrl.length > APP_SUGGESTION_MAX_URL_CHARS) {
    return String(
      fbt(
        "Homepage URL must be " +
          fbt.param("maxChars", String(APP_SUGGESTION_MAX_URL_CHARS)) +
          " characters or fewer.",
        "Validation error when the homepage URL exceeds the maximum length. {maxChars} is the numeric character limit.",
      ),
    );
  }
  if (!isValidHttpUrl(trimmedUrl)) {
    return String(
      fbt(
        "Homepage URL must be a valid http:// or https:// link.",
        "Validation error when the homepage URL is not an http or https URL. Keep the protocol names http:// and https:// recognizable.",
      ),
    );
  }

  const trimmedCool = whatsCool.trim();
  if (trimmedCool.length === 0) {
    return String(
      fbt(
        "Please tell us what's cool about this app.",
        "Validation error when the 'what's cool' description field is empty",
      ),
    );
  }
  if (trimmedCool.length > APP_SUGGESTION_MAX_DESCRIPTION_CHARS) {
    return String(
      fbt(
        "Description must be " +
          fbt.param("maxChars", String(APP_SUGGESTION_MAX_DESCRIPTION_CHARS)) +
          " characters or fewer.",
        "Validation error when the 'what's cool' description exceeds the maximum length. {maxChars} is the numeric character limit.",
      ),
    );
  }

  const trimmedEmail = replyEmail.trim();
  if (trimmedEmail.length > 0) {
    if (trimmedEmail.length > APP_SUGGESTION_MAX_EMAIL_CHARS) {
      return String(
        fbt(
          "Reply email must be " +
            fbt.param("maxChars", String(APP_SUGGESTION_MAX_EMAIL_CHARS)) +
            " characters or fewer.",
          "Validation error when the optional reply email exceeds the maximum length. {maxChars} is the numeric character limit.",
        ),
      );
    }
    if (!isValidAppSuggestionReplyEmail(trimmedEmail)) {
      return String(
        fbt(
          "Please enter a valid reply email address.",
          "Validation error when the optional reply email is present but not a valid email address",
        ),
      );
    }
  }

  return null;
}

function isValidHttpUrl(raw: string): boolean {
  try {
    const parsed = new URL(raw);
    return (
      (parsed.protocol === "http:" || parsed.protocol === "https:") &&
      parsed.hostname.length > 0
    );
  } catch {
    return false;
  }
}

async function readApiErrorMessage(response: Response): Promise<string> {
  try {
    const data = await response.json<ApiErrorPayload>();
    if (typeof data.message === "string" && data.message.trim().length > 0) {
      return data.message;
    }
  } catch {
    // Fall back to generic message when body is not JSON.
  }
  return String(
    fbt(
      "Something went wrong while sending your suggestion. Please try again.",
      "Generic error shown on the Suggest an app form when the API returns an unexpected failure",
    ),
  );
}
