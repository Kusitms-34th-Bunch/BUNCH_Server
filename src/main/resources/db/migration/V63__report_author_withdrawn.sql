-- The reports of a comment whose writer withdrew are closed with their own result, told apart from a comment the
-- writer deleted.
ALTER TABLE moderation_actions DROP CONSTRAINT moderation_actions_action_check;
ALTER TABLE moderation_actions ADD CONSTRAINT moderation_actions_action_check
    CHECK (action IN ('HIDE', 'UNHIDE', 'DELETE', 'DISMISS', 'AUTHOR_DELETED', 'AUTHOR_WITHDRAWN'));
