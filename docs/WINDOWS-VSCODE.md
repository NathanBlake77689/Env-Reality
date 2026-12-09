# Build Env Reality on Windows with VS Code

1. Install **JDK 21** and **Apache Maven 3.9+**.
2. Open PowerShell and verify `java -version` and `mvn -version`.
3. Install VS Code's **Extension Pack for Java**.
4. Open the project folder containing `pom.xml` (not the parent folder).
5. Open Terminal → New Terminal and run:
   ```powershell
   mvn clean package
   ```
6. The shaded JAR will be at `target\env-reality-1.7.0.jar`.

The project targets Java 21 and the Paper 1.21.x API (built against Paper 1.21.4). `mvn clean package` compiles the plugin and creates the shaded JAR with SQLite included.

If `mvn` is not recognized, install Maven, add its `bin` directory to Windows PATH, and restart VS Code. If PowerShell's command resolution is troublesome, use `mvn.cmd clean package`.
