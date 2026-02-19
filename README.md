# CS6650 Assignment 2 - Load Testing Client

## Group Members
- Ziqi(Odie)Yang, Runxin(Alex)Shao

## Project Structure
```
assignment2/
├── single-thread-test/    # Single-threaded baseline test
├── client-part1/          # Multi-threaded client (basic)
├── client-part2/          # Multi-threaded client (with latency stats)
├── generated-client/      # Auto-generated API client from OpenAPI spec
└── idl/                   # OpenAPI specification files
```

Server code is in `../assignment1-echo-service/`

## Prerequisites
- JDK 17
- Maven
- openapi-generator CLI (for regenerating client)

## How to Run

### 1. Generate API Client (if needed)
```bash
cd assignment2
openapi-generator generate \
  -i idl/improved_api.yaml \
  -g java \
  -o generated-client \
  --additional-properties=library=native,java8=false,dateLibrary=java8,apiPackage=io.swagger.client.api,modelPackage=io.swagger.client.model,invokerPackage=io.swagger.client
cd generated-client && mvn clean install -DskipTests
```

### 2. Single-Thread Test
```bash
cd single-thread-test
mvn clean compile exec:java -Dexec.mainClass="com.cs6650.client.SingleThreadTest" -Dexec.args="<SERVER_URL>"
```
Example: `-Dexec.args="http://54.213.223.204:8080/api"`

### 3. Client Part 1 (Multi-threaded)
```bash
cd client-part1
mvn clean compile exec:java -Dexec.mainClass="com.cs6650.client.LoadTestClient" -Dexec.args="<NUM_THREADS> <SERVER_URL>"
```
Example: `-Dexec.args="32 http://54.213.223.204:8080/api"`

### 4. Client Part 2 (With Statistics)
```bash
cd client-part2
mvn clean compile exec:java -Dexec.mainClass="com.cs6650.client.LoadTestClient2" -Dexec.args="<NUM_THREADS> <SERVER_URL>"
```
Outputs `records.csv` for throughput plotting.

### 5. Generate Throughput Plot
```bash
cd client-part2
pip3 install matplotlib
python3 plot_throughput.py records.csv
```