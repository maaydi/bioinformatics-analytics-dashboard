-- V1 inserted two test accounts with published passwords in every environment.
-- Remove them where the seeded password is still in use. An account whose password
-- was changed is kept, because someone may rely on it. Refresh tokens are removed
-- with the account (ON DELETE CASCADE).
--
-- Local test accounts are now opt-in: see db/dev/afterMigrate__test_accounts.sql.
DELETE
FROM auth.app_user
WHERE (username = 'user_test' AND password = '$2b$10$sd7Wth3x55Z/0F/iZ9qyzu5g0Ndz25F3Beez6qBPAMHQY7C.88Bsu')
   OR (username = 'admin_test' AND password = '$2b$10$oFip6L2K1z7zDJHFvehoy.axDZHiFVuMZK4Xx8G9pHRkoGqewgSQa');
