package io.github.roony11_1.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import io.github.roony11_1.api.ApiClient;
import io.github.roony11_1.base.BaseTest;

public class FuncionalidadV2Test extends BaseTest
{
    @Test
    @DisplayName("GUS-PF-004 - Listado de usuarios muestra columna Rol (v2.0)")
    void adminVeColumnaRolEnListadoUsuarios()
    {
        login("admin", "admin");
        driver.get(BASE_URL + "/usuarios");

        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));
        wait.until(ExpectedConditions.textToBePresentInElementLocated(
            By.tagName("body"), "Gesti\u00f3n de Usuarios"
        ));

        String contenidoPagina = driver.findElement(By.tagName("body")).getText();
        assertTrue(contenidoPagina.contains("Rol"), "La tabla de usuarios debe mostrar la columna 'Rol'.");
        assertTrue(
            contenidoPagina.contains("admin") || contenidoPagina.contains("medico") || contenidoPagina.contains("paciente"),
            "La tabla de usuarios debe mostrar el rol asignado a cada usuario."
        );
    }

    @Test
    @DisplayName("PAC-PF-001 - B\u00fasqueda por RUT muestra ficha del paciente y sus ex\u00e1menes (v2.0)")
    void medicoBuscaPorRutYVisualizaFichaPaciente() throws Exception
    {
        TokenJWT tokenMedico = login("medico", "medico");
        String rutPaciente = obtenerRutPacienteBase(tokenMedico.get());

        driver.get(BASE_URL + "/pacientes");
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));

        WebElement inputRut = wait.until(ExpectedConditions.visibilityOfElementLocated(
            By.cssSelector("input[placeholder='Ej: 12.345.678-9']")
        ));
        inputRut.clear();
        inputRut.sendKeys(rutPaciente);

        driver.findElement(By.xpath("//button[contains(.,'Buscar')]")).click();

        wait.until(ExpectedConditions.textToBePresentInElementLocated(
            By.tagName("body"), "Informaci\u00f3n del Paciente"
        ));

        String contenidoPagina = driver.findElement(By.tagName("body")).getText();
        assertTrue(contenidoPagina.contains(rutPaciente), "La ficha debe mostrar el RUT consultado.");
        assertTrue(contenidoPagina.toLowerCase().contains("listar ex\u00e1menes"), "La ficha debe incluir la secci\u00f3n de ex\u00e1menes del paciente.");
    }

    @Test
    @DisplayName("PAC-PF-002 - Rol paciente recibe 403 al consultar paciente por RUT (v2.0)")
    void pacienteRecibe403AlBuscarPacientePorRut() throws Exception
    {
        String tokenMedico = api.iniciarSesion("medico", "medico");
        String rutPaciente = obtenerRutPacienteBase(tokenMedico);

        TokenJWT tokenPaciente = login("paciente", "paciente");
        HttpResponse<String> resp = api.get("/pacientes/buscar/rut/" + rutPaciente, tokenPaciente.get());

        assertEquals(403, resp.statusCode(),
            "Un paciente no debe poder consultar /pacientes/buscar/rut/:rut. Body=" + resp.body());
        assertTrue(resp.body().contains("No tiene permisos para realizar esta acci\u00f3n"),
            "Se esperaba mensaje de denegaci\u00f3n por rol. Body=" + resp.body());
    }

    @Test
    @DisplayName("GEM-PF-004 - Listado de ex\u00e1menes muestra columna Documentos (v2.0)")
    void listadoExamenesMuestraColumnaDocumentos() throws Exception
    {
        TokenJWT tokenMedico = login("medico", "medico");
        String diagnosticoUnico = "Control columna documentos " + System.nanoTime();
        String payload = """
            {
                "paciente_id": 1,
                "tipo_examen_medico_id": 1,
                "diagnosis": "%s",
                "tratamiento": "Sin tratamiento",
                "observaciones": "Prueba columna documentos v2.0",
                "notas": "Automatizado Selenium"
            }
            """.formatted(diagnosticoUnico);

        HttpResponse<String> creado = api.postJson("/examenes", tokenMedico.get(), payload);
        assertEquals(201, creado.statusCode(), "No se pudo crear el examen de prueba: " + creado.body());
        long examenId = ApiClient.extraerId(creado.body());

        try
        {
            driver.get(BASE_URL + "/examenes");
            WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(10));

            wait.until(ExpectedConditions.textToBePresentInElementLocated(
                By.tagName("body"), "Gesti\u00f3n de Ex\u00e1menes M\u00e9dicos"
            ));

            String contenidoPagina = driver.findElement(By.tagName("body")).getText();
            assertTrue(contenidoPagina.contains("Documentos"), "El listado debe mostrar la columna 'Documentos'.");
            assertTrue(contenidoPagina.contains("Sin documentos"), "El examen sin adjuntos debe indicar 'Sin documentos'.");
        }
        finally
        {
            api.delete("/examenes/" + examenId, tokenMedico.get());
        }
    }

    private String obtenerRutPacienteBase(String token) throws Exception
    {
        HttpResponse<String> resp = api.get("/pacientes/1", token);
        assertEquals(200, resp.statusCode(), "No se pudo obtener el paciente base ID 1: " + resp.body());

        Matcher matcher = Pattern.compile("\"rut\"\\s*:\\s*\"([^\"]+)\"").matcher(resp.body());
        assertTrue(matcher.find(), "No se encontr\u00f3 el campo 'rut' en la respuesta: " + resp.body());
        return matcher.group(1);
    }
}