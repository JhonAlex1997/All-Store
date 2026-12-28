# Poner AllStore en un servidor

Guía para un VPS con **Ubuntu 24.04 LTS** (mínimo 4 GB de memoria; mejor 8 GB), sin paneles como cPanel.
En los ejemplos, cambia `sistema.mitienda.pe` por tu dominio y `IP` por la dirección del servidor.

## 1. Antes de empezar

- El servidor contratado: su **IP** y la contraseña de `root` (o tu llave SSH).
- Un **dominio** con un registro **A** (en el panel donde lo compraste) que apunte `sistema` a esa IP. Si el dominio
  tiene un registro AAAA, bórralo o apúntalo también al servidor.
- Una cuenta de Google Drive u OneDrive para las copias de seguridad.

## 2. Armar el paquete (en tu PC)

En PowerShell, desde la carpeta del proyecto:

```powershell
& "C:\Program Files\Git\bin\bash.exe" despliegue/preparar-paquete.sh
```

Deja `target/allstore-VERSION.tar.gz`. No lleva el `.env`, certificados ni datos. Llévalo al servidor:

```powershell
scp target/allstore-VERSION.tar.gz root@IP:/root/
```

## 3. Instalar

Entra al servidor:

```powershell
ssh root@IP
```

Y ahí:

```bash
tar -xzf allstore-VERSION.tar.gz
cd allstore-VERSION
bash instalar.sh --dominio sistema.mitienda.pe --correo tu@correo.com
```

Instala Java 21, PostgreSQL 17 y Nginx, crea la base con una contraseña aleatoria, obtiene el `https` gratuito (se renueva
solo), cierra los demás puertos y deja el sistema encendido, también después de reiniciar el servidor. Al terminar muestra la
**contraseña inicial de `admin`: anótala, sale una sola vez**, y cámbiala al entrar.

Si se corta (por ejemplo, porque el dominio aún no apunta al servidor), corrige y repite el mismo comando: no borra nada.

## 4. Copias de seguridad fuera del servidor

El sistema copia la base cada 2 horas y borra solo las copias viejas. Para que además salgan del servidor, entra con este túnel, que lleva el permiso al
navegador de tu PC:

```powershell
ssh -L 53682:localhost:53682 root@IP
```

```bash
bash /opt/allstore/bin/conectar-nube.sh drive      # u onedrive
```

Se suben cada hora a la carpeta `AllStore`. En **Monitoreo** se ve la última subida, y si pasan 3 horas sin que una copia
salga del servidor, aparece una alerta crítica.

**Guarda aparte** el archivo `/etc/allstore/.env` y el certificado digital: no van en las copias.

```powershell
scp root@IP:/etc/allstore/.env D:\claves-allstore\
```

## 5. Cargar los datos y practicar

SUNAT empieza apagado: nada se envía. Hazlo en este orden para que la práctica no gaste números de tus series:

1. Registra la empresa, los locales, las series, los productos con precio y stock, y los usuarios.
2. En **Monitoreo → Copias de seguridad**, pulsa **Hacer una ahora**. Anota la hora: es tu punto de partida.
3. Practica: ventas, anulaciones, cierre de caja.
4. Vuelve al punto de partida; las ventas de práctica desaparecen:

```bash
ls /var/lib/allstore/respaldos
bash /opt/allstore/bin/restaurar.sh /var/lib/allstore/respaldos/allstore_AAAAMMDD-HHMMSS.dump
```

## 6. Pasar a producción

Necesitas estar habilitado en SUNAT como emisor con sistema propio (SEE Del Contribuyente), un usuario secundario SOL y el
certificado digital. **Haz antes el paso 4 de arriba**: al encender SUNAT se envía todo lo que esté pendiente.

1. Sube el certificado desde tu PC:

```powershell
scp certificado.p12 root@IP:/etc/allstore/certificado.p12
```

2. En el servidor, que solo lo lea el sistema:

```bash
chown root:allstore /etc/allstore/certificado.p12
chmod 640 /etc/allstore/certificado.p12
nano /etc/allstore/.env
```

3. En el `.env` completa `SUNAT_USUARIO_SOL` (sin el RUC delante), `SUNAT_CLAVE_SOL`, `SUNAT_CERTIFICADO_CLAVE` y, si las
   usas, las credenciales de API; y cambia:

```
SUNAT_HABILITADO=true
SUNAT_ENTORNO=PRODUCCION
SUNAT_CERTIFICADO_RUTA=/etc/allstore/certificado.p12
```

4. Reinicia y comprueba que diga `active (running)`:

```bash
systemctl restart allstore
systemctl status allstore
```

5. Emite **una** boleta real de una venta real y espera a que figure **Aceptada**. Recién entonces abre a todos. Mantén tu
   forma actual de emitir como respaldo las primeras semanas, con series distintas.

## 7. Actualizar

Arma y sube el paquete nuevo (paso 2) y, en el servidor:

```bash
tar -xzf allstore-VERSION.tar.gz
cd allstore-VERSION
bash actualizar.sh
```

Hace una copia de la base antes; si la versión nueva no arranca, vuelve sola a la anterior. Hazlo con la tienda cerrada.

## 8. Si se pierde el servidor

1. Instala en uno nuevo (pasos 2 y 3) y apunta el dominio a su IP.
2. Baja de la nube la última copia y súbela con `scp` a `/root/`.
3. `bash /opt/allstore/bin/restaurar.sh /root/allstore_AAAAMMDD-HHMMSS.dump`
4. Repite los pasos 4 y 6 con el `.env` y el certificado que guardaste aparte. La `DB_PASSWORD` y el `DB_URL` son los del
   servidor nuevo: no los reemplaces.

**Antes de volver a vender**, compara en SUNAT el último número emitido de cada serie: las ventas posteriores a la copia no
están en la base y sus números ya se usaron. Si faltan, registra una serie nueva y sigue con ella.

## 9. Comandos útiles

| Para | Comando |
| --- | --- |
| Ver si está encendido | `systemctl status allstore` |
| Ver qué está pasando | `journalctl -u allstore -f` |
| Reiniciarlo | `systemctl restart allstore` |
| Ver la última subida de copias | `journalctl -u allstore-copias -n 20` |
| Subir las copias ahora | `systemctl start allstore-copias` |

Para enterarte de una caída, crea un monitor gratuito (UptimeRobot u otro) sobre `https://sistema.mitienda.pe/actuator/health`.
