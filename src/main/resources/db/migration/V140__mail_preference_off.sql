-- Outgoing mail is no longer redirected to one inbox, so nobody receives any until they switch it on.
UPDATE mail_preference SET enabled = FALSE;
