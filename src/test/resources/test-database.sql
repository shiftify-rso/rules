-- Runs as the container's superuser before the service starts, like the users from charts/service-db.
CREATE ROLE rules LOGIN PASSWORD 'rules';
ALTER DATABASE rules OWNER TO rules;
