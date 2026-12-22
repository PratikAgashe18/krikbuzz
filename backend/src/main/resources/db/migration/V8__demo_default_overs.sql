-- Set default overs limit for the demo match to 20 overs per innings.
UPDATE matches
SET overs_limit = 20
WHERE id = 'demo' AND overs_limit = 5;
