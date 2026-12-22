-- Tighten chat message length limit from 500 to 300 characters.
UPDATE chat_messages
SET text = LEFT(text, 300)
WHERE CHAR_LENGTH(text) > 300;

ALTER TABLE chat_messages
    ALTER COLUMN text TYPE VARCHAR(300);
