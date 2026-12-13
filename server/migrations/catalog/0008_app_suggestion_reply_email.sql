-- Optional reply-to email address for users who want a response to their app suggestion.
ALTER TABLE app_suggestions ADD COLUMN reply_email TEXT;
