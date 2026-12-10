CREATE TABLE users (username varchar(100) NOT NULL PRIMARY KEY, password varchar(200) NOT NULL, enabled boolean NOT NULL);
CREATE TABLE authorities (username varchar(100) NOT NULL, authority varchar(50) NOT NULL, CONSTRAINT fk_authorities_users FOREIGN KEY(username) REFERENCES users(username), UNIQUE KEY ix_auth_username(username,authority));
CREATE UNIQUE INDEX ux_registered_client_id ON oauth2_registered_client(client_id);
