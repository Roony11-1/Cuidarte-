package io.github.roony11_1.tests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import io.github.roony11_1.base.BaseTest;
import io.github.roony11_1.dao.UsuarioDao;

public class RegistroTest extends BaseTest
{
    private final UsuarioDao usuarios = new UsuarioDao();

    @Test
    @DisplayName("GUS-PF-001 - Registro de usuario con RUT válido")
    void registroConRutValido()
    {
        var usuarioTest = crearUsuarioUnico("ricardito", "ContraseñaHiperSegura");
        String rutValido = generarRutUnico(true);

        completarYEnviarRegistro(usuarioTest.usuario(), usuarioTest.correo(), rutValido, usuarioTest.password());

        new WebDriverWait(driver, Duration.ofSeconds(10))
            .until(ExpectedConditions.urlContains("/login"));

        assertTrue(
            usuarios.existsByNombreUsuario(usuarioTest.usuario()),
            "El usuario con RUT válido debió quedar registrado en la base de datos."
        );
    }

    @Test
    @DisplayName("GUS-PF-001 - Registro sin RUT debe ser rechazado (RUT obligatorio v2.0)")
    @Disabled("Defecto del sistema Cuidarte+ v2.0")
    void registroSinRutDeberiaSerRechazado()
    {
        var usuarioTest = crearUsuarioUnico("sinrut", "ContraseñaHiperSegura");

        completarYEnviarRegistro(usuarioTest.usuario(), usuarioTest.correo(), "", usuarioTest.password());

        esperarBreve(2);

        assertFalse(
            usuarios.existsByNombreUsuario(usuarioTest.usuario()),
            "Defecto v2.0: el registro permitió crear usuario sin RUT a pesar de ser obligatorio."
        );
    }

    @Test
    @DisplayName("GUS-PF-001 - Registro con RUT de formato inválido debe ser rechazado")
    void registroConRutFormatoInvalidoDeberiaSerRechazado()
    {
        var usuarioTest = crearUsuarioUnico("rutformato", "ContraseñaHiperSegura");

        completarYEnviarRegistro(usuarioTest.usuario(), usuarioTest.correo(), "12345", usuarioTest.password());

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(5));
        wait.until(ExpectedConditions.textToBePresentInElementLocated(
            By.tagName("body"), "El RUT debe tener formato válido"
        ));

        assertFalse(
            usuarios.existsByNombreUsuario(usuarioTest.usuario()),
            "El registro con formato de RUT inválido no debió persistir el usuario."
        );
    }

    @Test
    @DisplayName("GUS-PF-001 - Registro con dígito verificador inválido debe ser rechazado")
    @Disabled("Defecto del sistema Cuidarte+ v2.0")
    void registroConDigitoVerificadorInvalidoDeberiaSerRechazado()
    {
        var usuarioTest = crearUsuarioUnico("rutdv", "ContraseñaHiperSegura");
        String rutDvInvalido = generarRutUnico(false);

        completarYEnviarRegistro(usuarioTest.usuario(), usuarioTest.correo(), rutDvInvalido, usuarioTest.password());

        esperarBreve(2);

        assertFalse(
            usuarios.existsByNombreUsuario(usuarioTest.usuario()),
            "Defecto v2.0: el sistema aceptó un RUT con dígito verificador inválido (" + rutDvInvalido + ")."
        );
    }

    private void completarYEnviarRegistro(String usuario, String correo, String rut, String password)
    {
        driver.get(BASE_URL + "/registro");

        driver.findElement(By.id("nombre_usuario")).sendKeys(usuario);
        driver.findElement(By.id("correo")).sendKeys(correo);
        if (rut != null && !rut.isEmpty())
        {
            driver.findElement(By.id("rut")).sendKeys(rut);
        }
        driver.findElement(By.id("password")).sendKeys(password);

        driver.findElement(By.cssSelector("[data-testid='button-registro-crear-cuenta']")).click();
    }

    private static String generarRutUnico(boolean dvValido)
    {
        long base = 20_000_000L + (Math.abs(System.nanoTime()) % 9_000_000L);
        long temp = base;
        int suma = 0;
        int multiplicador = 2;

        while (temp > 0)
        {
            suma += (int) (temp % 10) * multiplicador;
            temp /= 10;
            multiplicador = (multiplicador == 7) ? 2 : multiplicador + 1;
        }

        int resto = 11 - (suma % 11);
        String dvCorrecto = (resto == 11) ? "0" : (resto == 10) ? "K" : String.valueOf(resto);

        if (dvValido)
        {
            return base + "-" + dvCorrecto;
        }

        String dvIncorrecto = "0".equals(dvCorrecto) ? "1" : "0";
        return base + "-" + dvIncorrecto;
    }

    private static void esperarBreve(int segundos)
    {
        try
        {
            Thread.sleep(segundos * 1000L);
        }
        catch (InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
    }
}