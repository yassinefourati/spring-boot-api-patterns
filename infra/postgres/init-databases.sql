-- Create a database for each reference project
CREATE DATABASE rest_ref;
CREATE DATABASE graphql_ref;
CREATE DATABASE soap_ref;
CREATE DATABASE grpc_ref;
CREATE DATABASE ws_ref;
CREATE DATABASE sse_ref;
CREATE DATABASE webhook_ref;
CREATE DATABASE kafka_ref;
CREATE DATABASE rabbitmq_ref;
CREATE DATABASE fileapi_ref;

-- Grant privileges
GRANT ALL PRIVILEGES ON DATABASE rest_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE graphql_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE soap_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE grpc_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE ws_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE sse_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE webhook_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE kafka_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE rabbitmq_ref TO postgres;
GRANT ALL PRIVILEGES ON DATABASE fileapi_ref TO postgres;
