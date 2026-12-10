package io.github.roony11_1.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.function.Predicate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import io.github.roony11_1.base.BaseTest;

/**
 * GUS-PNF-003 · Verificación de flujo con teclado y legibilidad (v2.0).
 *
 * <p>Requerimiento: NFR-USAB-1. Tipo: No funcional / Usabilidad y accesibilidad.
 * Viewport: 1366x768.</p>
 *
 * <p>Cambios respecto de la iteración anterior:</p>
 * <ul>
 *   <li>El listado general de pacientes ya no existe: la pantalla es un buscador por
 *       RUT. El test del listado se reemplazó por el recorrido del buscador.</li>
 *   <li>"Tipo de Examen" es ahora un Autocomplete (input con role=combobox).</li>
 *   <li>La zona de carga dice "Arrastra archivos aquí" (plural).</li>
 * </ul>
 *
 * <p><b>Checklist manual (no automatizado):</b> contraste (4.5:1), tamaño de fuente
 * (&ge;16 px), legibilidad, tamaño de objetivos (24x24 px mínimo) y foco perceptible.</p>
 */
public class UsabilidadTecladoTest extends BaseTest
{
    private static final int MAX_TABS = 80;

    @BeforeEach
    void configurarViewport()
    {
        driver.manage().window().setSize(new Dimension(1366, 768));
    }

    /**
     * GUS-PNF-003 · El login se completa solo con teclado: Tab entre campos,
     * Shift+Tab para volver, Enter para enviar.
     */
    @Test
    @DisplayName("GUS-PNF-003 · Login completable solo con teclado")
    void loginSoloConTeclado()
    {
        driver.get(BASE_URL + "/login");

        new WebDriverWait(driver, Duration.ofSeconds(15)).until(
            ExpectedConditions.visibilityOfElementLocated(By.id("nombre_usuario")));

        WebElement usuario = tabularHasta("campo 'Nombre de usuario'",
            el -> "nombre_usuario".equals(el.getAttribute("id")), 15);

        usuario.sendKeys("medico");

        WebElement password = tabularHasta("campo 'Contraseña'",
            el -> "password".equals(el.getAttribute("id")), 5);

        password.sendKeys("medico");

        pulsarShiftTab();

        assertEquals("nombre_usuario", driver.switchTo().activeElement().getAttribute("id"),
            "Shift+Tab debía volver al campo 'Nombre de usuario'");

        pulsar(Keys.TAB);

        assertEquals("password", driver.switchTo().activeElement().getAttribute("id"),
            "Tab debía volver al campo 'Contraseña'");

        WebElement boton = tabularHasta("botón 'Entrar'",
            el -> "button-login".equals(el.getAttribute("data-testid")), 5);

        boton.sendKeys(Keys.ENTER);

        new WebDriverWait(driver, Duration.ofSeconds(15)).until(
            d -> d.getCurrentUrl().contains("/home"));

        String token = (String) jsExecutor.executeScript(
            "return localStorage.getItem('token')");

        assertNotNull(token, "El login enviado con Enter no almacenó el token");
    }

    /**
     * GUS-PNF-003 (v2.0) · El buscador de pacientes por RUT se completa solo con
     * teclado: Tab hasta el campo, escribir el RUT, Tab hasta "Buscar" y Enter.
     */
    @Test
    @DisplayName("GUS-PNF-003 · Búsqueda de paciente por RUT solo con teclado")
    void busquedaPacientePorRutConTeclado()
    {
        login("medico", "medico");

        driver.get(BASE_URL + "/pacientes");

        new WebDriverWait(driver, Duration.ofSeconds(25)).until(
            ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector("input[placeholder^='Ej: 12']")));

        WebElement campoRut = tabularHasta("campo 'Buscar por RUT'",
            el -> "Ej: 12.345.678-9".equals(el.getAttribute("placeholder")), MAX_TABS);

        campoRut.sendKeys("11111111-1");

        WebElement botonBuscar = tabularHasta("botón 'Buscar'",
            el -> "button".equals(el.getTagName()) && el.getText().contains("Buscar"), 3);

        botonBuscar.sendKeys(Keys.ENTER);

        // La ficha del paciente 11111111-1 (Juan Pérez en los datos de prueba)
        new WebDriverWait(driver, Duration.ofSeconds(20)).until(
            ExpectedConditions.textToBePresentInElementLocated(By.tagName("body"), "Juan"));

        WebElement registrar = tabularHasta("botón 'Registrar Paciente'",
            el -> "button".equals(el.getTagName())
                && el.getText().contains("Registrar Paciente"), MAX_TABS);

        assertTrue(registrar.isDisplayed(),
            "El botón 'Registrar Paciente' debía ser alcanzable con Tab");
    }

    /**
     * GUS-PNF-003 · El formulario de examen respeta un orden lógico de tabulación
     * desde los selectores hasta el botón de envío, incluida el área de adjuntos.
     */
    @Test
    @DisplayName("GUS-PNF-003 · Formulario de examen navegable solo con teclado")
    void formularioExamenNavegableConTeclado()
    {
        login("medico", "medico");

        driver.get(BASE_URL + "/examenes");

        new WebDriverWait(driver, Duration.ofSeconds(25)).until(
            ExpectedConditions.elementToBeClickable(tab("Listar Exámenes")));

        tabularHasta("pestaña 'Listar Exámenes'",
            el -> esTab(el, "Listar Exámenes"), MAX_TABS);

        pulsar(Keys.ARROW_RIGHT);

        assertTrue(esTab(driver.switchTo().activeElement(), "Nuevo Examen"),
            "La flecha derecha debía mover el foco a 'Nuevo Examen'. Activo: "
                + describirActivo());

        driver.switchTo().activeElement().sendKeys(Keys.ENTER);

        // v2.0: "Tipo de Examen" es un Autocomplete (input con role=combobox)
        new WebDriverWait(driver, Duration.ofSeconds(30)).until(
            ExpectedConditions.visibilityOfElementLocated(
                By.cssSelector("form input[role='combobox']")));

        tabularHasta("campo 'Tipo de Examen'",
            el -> "combobox".equals(el.getAttribute("role")), 10);

        tabularHasta("selector 'Paciente'",
            el -> "mui-component-select-paciente_id".equals(
                el.getAttribute("id")), 5);

        tabularHasta("campo 'Diagnóstico'",
            el -> "diagnosis".equals(el.getAttribute("name")), 5);

        tabularHasta("campo 'Tratamiento'",
            el -> "tratamiento".equals(el.getAttribute("name")), 5);

        tabularHasta("campo 'Observaciones'",
            el -> "observaciones".equals(el.getAttribute("name")), 5);

        tabularHasta("campo 'Notas'",
            el -> "notas".equals(el.getAttribute("name")), 5);

        WebElement dropzone = tabularHasta("zona de carga de documentos",
            el -> el.getText().contains("Arrastra archivos aquí"), 5);

        assertEquals("0", dropzone.getAttribute("tabindex"),
            "La zona de carga debía ser alcanzable con teclado (tabindex=0)");

        WebElement boton = tabularHasta("botón 'Crear Examen'",
            el -> "button".equals(el.getTagName())
                && el.getText().contains("Crear Examen"), 5);

        assertTrue(boton.isDisplayed(), "El botón 'Crear Examen' debía ser visible");
    }

    // ------------------------------------------------------------------
    // Navegación con teclado
    // ------------------------------------------------------------------

    /**
     * Avanza con Tab hasta que el elemento activo cumpla la condición. Exige que
     * el foco sea visible ({@code :focus-visible}) en cada parada.
     */
    private WebElement tabularHasta(
        String descripcion, Predicate<WebElement> condicion, int maxTabs)
    {
        for (int intento = 0; intento < maxTabs; intento++)
        {
            pulsar(Keys.TAB);

            WebElement activo = driver.switchTo().activeElement();

            if (!condicion.test(activo))
                continue;

            assertTrue(focoVisible(),
                "El foco de " + descripcion + " no es visible (:focus-visible). Activo: "
                    + describirActivo());

            return activo;
        }

        throw new AssertionError("No se alcanzó " + descripcion + " con Tab en "
            + maxTabs + " intentos. Activo: " + describirActivo());
    }

    private void pulsar(CharSequence tecla)
    {
        new Actions(driver).sendKeys(tecla).perform();
    }

    private void pulsarShiftTab()
    {
        new Actions(driver)
            .keyDown(Keys.SHIFT)
            .sendKeys(Keys.TAB)
            .keyUp(Keys.SHIFT)
            .perform();
    }

    private boolean focoVisible()
    {
        return Boolean.TRUE.equals(jsExecutor.executeScript(
            "return document.activeElement.matches(':focus-visible')"));
    }

    private static By tab(String etiqueta)
    {
        return By.xpath("//*[@role='tab' and contains(normalize-space(.), '"
            + etiqueta + "')]");
    }

    private static boolean esTab(WebElement elemento, String etiqueta)
    {
        String texto = elemento.getText();

        return "tab".equals(elemento.getAttribute("role"))
            && texto != null
            && texto.toLowerCase().contains(etiqueta.toLowerCase());
    }

    private String describirActivo()
    {
        WebElement activo = driver.switchTo().activeElement();

        return activo.getTagName()
            + "[id=" + activo.getAttribute("id")
            + ", name=" + activo.getAttribute("name")
            + ", testid=" + activo.getAttribute("data-testid")
            + ", texto=" + activo.getText() + "]";
    }
}
