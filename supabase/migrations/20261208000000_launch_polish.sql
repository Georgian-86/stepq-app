-- Launch polish (Dec 2026)
--
-- 1. Free plan sends 5 water reminders a day (was 3). Only changes the row while it still
--    holds the old default, so a value an admin set by hand is kept.
update app.plan_features
   set free_value = 5, updated_at = now()
 where key = 'water_reminders' and free_value = 3;
