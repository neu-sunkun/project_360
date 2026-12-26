-- Shared scope for Client 360 list/categories and Master Search preview/count/export.
-- All account groups/types/statuses are included; accounts without a group code are excluded.
-- Keep a predicate here: callers append optional AND conditions.
a.account_group_code is not null
