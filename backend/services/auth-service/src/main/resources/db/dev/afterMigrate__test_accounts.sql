-- LOCAL DEVELOPMENT ONLY. The passwords of these accounts are public.
-- Flyway runs this callback after each migrate, but only when classpath:db/dev is
-- listed in spring.flyway.locations (APP_AUTH_FLYWAY_LOCATIONS). It is off by default.
-- Existing accounts are left unchanged.
--
-- Bcrypt hashes of 'password' (user_test) and 'admin123' (admin_test).
INSERT INTO auth.app_user (username, password, role, status)
VALUES ('user_test',
        '$2b$10$sd7Wth3x55Z/0F/iZ9qyzu5g0Ndz25F3Beez6qBPAMHQY7C.88Bsu',
        'ROLE_USER',
        'ACTIVE'),
       ('admin_test',
        '$2b$10$oFip6L2K1z7zDJHFvehoy.axDZHiFVuMZK4Xx8G9pHRkoGqewgSQa',
        'ROLE_ADMIN',
        'ACTIVE')
ON CONFLICT (username) DO NOTHING;
