# Proyecto 01 · Gestión de pedidos

Práctica de auditoría y refactorización en Java 21. El backend HTTP y el frontend consultan las tablas `customers` y `orders` en PostgreSQL. El modo `legacy` es el punto de partida del ejercicio. El modo `refactored` sirve para contrastar el rediseño.

## 1. Verificar el entorno en Windows

Instale JDK 21, Apache Maven y PostgreSQL 17 con su cliente `psql`. Use PowerShell y abra la carpeta extraída que contiene `pom.xml`. Los enlaces a los instaladores y a sus guías están al final del documento.

```powershell
java -version
javac -version
mvn -v
psql --version
```

`mvn -v` debe indicar que Maven está usando **Java 21**. Si Windows instaló PostgreSQL en la ruta predeterminada y PowerShell no reconoce `psql`, agregue su carpeta `bin` a la sesión actual.

```powershell
$env:Path = "C:\Program Files\PostgreSQL\17\bin;$env:Path"
psql --version
```

## 2. Crear la base de datos local

Inicie sesión en el PostgreSQL instalado en el equipo. Ingrese la contraseña del usuario administrador `postgres` que definió al instalarlo. Si configuró un puerto diferente, úselo aquí y en `PGPORT` en el siguiente paso.

```powershell
psql -X -h 127.0.0.1 -p 5432 -U postgres -d postgres -W
```

En la consola de **psql**, si el usuario y la base de esta práctica aún no existen, escriba lo siguiente línea por línea. `\password` solicita una contraseña para el usuario de la aplicación. Consérvela para el siguiente paso.

```sql
CREATE ROLE devsenior LOGIN;
\password devsenior
CREATE DATABASE devsenior_pedidos OWNER devsenior;
\q
```

Si ya preparó estos objetos, salga con `\q` y use las credenciales de la cuenta `devsenior` existente. Realice la práctica sobre una base de aula de la que esa cuenta sea propietaria.

## 3. Cargar el esquema y los datos

De vuelta en **PowerShell**, desde la raíz del proyecto, configure la conexión para esta sesión, ejecute los dos archivos SQL y compruebe el catálogo. En un entorno nuevo, la consulta devuelve 30 pedidos por estado. Si un script falla, corrija ese error antes del arranque.

```powershell
$env:PGHOST = '127.0.0.1'
$env:PGPORT = '5432'
$env:PGDATABASE = 'devsenior_pedidos'
$env:PGUSER = 'devsenior'
$clave = Read-Host 'Contraseña del usuario devsenior' -AsSecureString
$env:PGPASSWORD = [System.Net.NetworkCredential]::new('', $clave).Password
Remove-Variable clave

psql -X -v ON_ERROR_STOP=1 -f .\db\01_schema.sql -f .\db\02_seed.sql
psql -X -v ON_ERROR_STOP=1 -c "SELECT status, COUNT(*) FROM orders GROUP BY status ORDER BY status;"
```

## 4. Compilar y abrir la aplicación Java

En la **misma PowerShell** y desde donde está `pom.xml`, ejecute ambos comandos en orden. La primera compilación descarga pgJDBC y los complementos de Maven.

```powershell
mvn -DskipTests compile dependency:copy-dependencies
$env:PORT = '8081'
$env:APP_MODE = 'legacy'
java --add-modules jdk.httpserver -cp "target\classes;target\dependency\*" devsenior.pedidos.Main
```

Deje abierta esa terminal y abra [http://127.0.0.1:8081](http://127.0.0.1:8081). Cambie el filtro entre pagados, pendientes y cancelados. Si el puerto HTTP 8081 está ocupado, cambie `PORT` y use ese valor en el navegador. Desde otra terminal o desde el navegador, consulte las rutas siguientes.

| Ruta | Qué comprueba |
| --- | --- |
| `/` | Frontend del proyecto. |
| `/ready` | Acceso a las tablas en PostgreSQL. |
| `/api/orders?status=PAID` | Listado de pedidos pagados. |
| `/api/summary?status=PAID` | Cantidad y total en centavos. |

Para depurar desde el IDE, ejecute la clase `devsenior.pedidos.Main` y configure en la ejecución las mismas variables `PGHOST`, `PGPORT`, `PGDATABASE`, `PGUSER`, `PGPASSWORD`, `PORT` y `APP_MODE`.

## 5. Comparar el código anterior con el rediseño

1. Examine `src/main/java/devsenior/pedidos/adapters/LegacyQueries.java`. Identifique el uso de `SELECT a.*`, el filtrado en Java y el cálculo del resumen por recorrido de filas.
2. Detenga el proceso con **Ctrl+C**. En la misma PowerShell cambie el modo y vuelva a ejecutar Java.

```powershell
$env:APP_MODE = 'refactored'
java --add-modules jdk.httpserver -cp "target\classes;target\dependency\*" devsenior.pedidos.Main
```

3. Confirme que los pedidos y totales por estado coinciden. Revise `QueryService.java`, el puerto `Repository.java` y el adaptador `PostgresRepository.java`. El notebook desarrolla la secuencia de clase y la comprobación con un repositorio de prueba.

## Si algo falla al iniciar

| Mensaje o síntoma | Qué verificar |
| --- | --- |
| Maven muestra otra versión de Java | Revise `JAVA_HOME`, abra otra PowerShell y compruebe `mvn -v`. |
| PostgreSQL rechaza la conexión | Compruebe que el servicio de PostgreSQL esté iniciado y que `PGPORT` coincida con el puerto de la instalación. |
| PostgreSQL rechaza la contraseña | Vuelva a ingresar la contraseña de `devsenior` del paso 2 y compruebe `PGUSER`. |
| Falta una tabla o la aplicación no inicia | Confirme que ejecutó ambos scripts SQL en `devsenior_pedidos` y que Java se inicia en la misma terminal de configuración. |
| Error de puerto ocupado en Java | Use otro puerto HTTP con `$env:PORT = '8085'`. |

## Ejecución posterior con contenedores

El proyecto incluye `compose.yaml` para una práctica posterior. El PostgreSQL de esa modalidad se publica en el puerto 5541 del equipo. La aplicación contenedorizada recibe su configuración de conexión directamente de Compose.

**Documentación oficial** · [JDK 21 en Windows](https://learn.microsoft.com/es-es/windows/dev-environment/java) · [Instalación de Maven](https://maven.apache.org/install.html) · [PostgreSQL para Windows](https://www.postgresql.org/download/windows/)
