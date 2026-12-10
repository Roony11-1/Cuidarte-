package io.github.roony11_1.tests;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriverException;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import io.github.roony11_1.base.BaseTest;
import io.github.roony11_1.dao.DocumentoExamenDao;

/**
 * GEM-PF-001 · Registro de nuevo examen médico con adjuntos (v2.0).
 *
 * <p>Requerimientos: RF-3.1, RF-4.3 (ERS 2.0: solo PDF, hasta 10 por examen,
 * máximo 10 MB por archivo). Incidente de referencia: INC-DIN-02.</p>
 *
 * <p>Cambios respecto de la iteración anterior:</p>
 * <ul>
 *   <li>El campo "Tipo de Examen" es ahora un Autocomplete (antes un Select).</li>
 *   <li>Se permiten hasta 10 PDF por examen; JPG/PNG ya no son válidos.</li>
 *   <li>Los toasts cambiaron a plural ("Documentos subidos exitosamente").</li>
 *   <li>Los tests de DOC y PPT siguen deshabilitados: la v2.0 solo admite PDF.</li>
 * </ul>
 */
public class ExamenesTest extends BaseTest
{
    private static final long PACIENTE_ID = 1L;
    private static final long TIPO_EXAMEN_ID = 1L;
    private static final String TIPO_EXAMEN = "Hemograma completo";
    private static final String RUT_PACIENTE = "11111111-1";

    private static final int TAMANO_DOC = 218;
    private static final int TAMANO_PDF_11MB = 11 * 1024 * 1024;

    private static final String TOAST = "//*[@data-sonner-toast]";

    private final DocumentoExamenDao documentos = new DocumentoExamenDao();

    @Test
    @DisplayName("GEM-PF-001 - Médico crea examen con 1 PDF válido")
    void crearExamenConPDFValido() throws Exception
    {
        login("medico", "medico");

        long examenPrevio = ultimoExamenId();

        Path pdf = crearArchivo("gem-pf-001", "muestra.pdf", TAMANO_DOC, "%PDF-1.4\n%");

        abrirNuevoExamen();
        seleccionarTipoYPaciente();
        completarCamposMedicos();
        adjuntarArchivos(1, pdf);
        enviarFormulario();

        esperarToast("Examen creado exitosamente", 20);
        esperarToast("Documentos subidos exitosamente", 25);

        long examenId = assertNuevoExamen(examenPrevio);

        assertEquals(
            1,
            documentos.contarDocumentos(examenId),
            "Se esperaba exactamente un documento almacenado para el examen " + examenId
        );
    }

    @Test
    @DisplayName("GEM-PF-001 - Médico crea examen con 10 PDF (límite máximo v2.0)")
    void crearExamenConDiezPdf() throws Exception
    {
        login("medico", "medico");

        long examenPrevio = ultimoExamenId();

        Path[] pdfs = crearPdfs("gem-pf-001-x10", 10);

        abrirNuevoExamen();
        seleccionarTipoYPaciente();
        completarCamposMedicos();
        adjuntarArchivos(10, pdfs);
        enviarFormulario();

        esperarToast("Examen creado exitosamente", 20);
        esperarToast("Documentos subidos exitosamente", 40);

        long examenId = assertNuevoExamen(examenPrevio);

        assertEquals(
            10,
            documentos.contarDocumentos(examenId),
            "Se esperaban 10 documentos almacenados para el examen " + examenId
        );
    }

    @Test
    @DisplayName("GEM-PF-001 - 11 PDF: el undécimo no se almacena (límite de 10)")
    @Disabled("Defecto del sistema Cuidarte+ v2.0")
    void rechazaOnceArchivos() throws Exception
    {
        login("medico", "medico");

        long examenPrevio = ultimoExamenId();

        Path[] pdfs = crearPdfs("gem-pf-001-x11", 11);

        abrirNuevoExamen();
        seleccionarTipoYPaciente();
        completarCamposMedicos();
        adjuntarArchivos(11, pdfs);
        enviarFormulario();

        esperarToast("Examen creado exitosamente", 20);
        esperarToast("Error al subir documentos", 30);

        long examenId = assertNuevoExamen(examenPrevio);

        assertAll("GEM-PF-001 · Límite de 10 documentos",
            () -> assertEquals(
                0,
                documentos.contarDocumentos(examenId),
                "Con 11 archivos no debió almacenarse ninguno (carga no atómica)."
            ),
            // Hallazgo v2.0: el mensaje no explica el límite. Este assert falla
            // mientras la UI solo muestre el toast genérico.
            () -> assertTrue(
                hayToastCon("10 archivos") || hayToastCon("máximo") || hayToastCon("límite"),
                "El mensaje de error no explica el límite de 10 documentos por examen."
            )
        );
    }

    @Test
    @DisplayName("GEM-PF-001 - Una imagen (PNG) no se acepta como adjunto")
    @Disabled("Defecto del sistema Cuidarte+ v2.0")
    void rechazaImagen() throws Exception
    {
        login("medico", "medico");

        Path imagen = crearArchivo("gem-pf-001-img", "muestra.png", TAMANO_DOC, null);

        abrirNuevoExamen();
        seleccionarTipoYPaciente();
        adjuntarSinEsperar(imagen);

        // Espera a que la UI reaccione (toast) antes de revisar la lista de adjuntos
        esperar(10).until(ExpectedConditions.visibilityOfElementLocated(
            By.xpath(TOAST)
        ));

        assertAll("GEM-PF-001 · Adjunto de imagen",
            () -> assertTrue(
                driver.findElements(By.xpath("//*[contains(@aria-label,'Eliminar muestra')]"))
                    .isEmpty(),
                "La imagen quedó encolada como adjunto; solo debe aceptarse PDF."
            ),
            // Hallazgo v2.0 (NFR-USAB-3): el toast dice "0 archivo(s) listo(s)" y no
            // explica por qué se rechazó. Falla mientras el mensaje sea ese.
            () -> assertFalse(
                hayToastCon("0 archivo"),
                "La UI informa '0 archivo(s) listo(s) para subir' sin explicar que solo se admite PDF."
            )
        );
    }

    @Test
    @Disabled("v2.0 solo admite PDF; el caso DOC ya no aplica al alcance del ERS 2.0.")
    @DisplayName("GEM-PF-001 - Médico adjunta DOC y queda almacenado")
    void adjuntaDoc()
    {
    }

    @Test
    @Disabled("v2.0 solo admite PDF; el caso PPT ya no aplica al alcance del ERS 2.0.")
    @DisplayName("GEM-PF-001 - Médico adjunta PPT y queda almacenado")
    void adjuntaPpt()
    {
    }

    @Test
    @DisplayName("GEM-PF-001 - PDF de 11MB: el examen queda sin documento (INC-DIN-02)")
    @Disabled("Defecto del sistema Cuidarte+ v2.0")
    void rechazaPdfDe11MB() throws Exception
    {
        login("medico", "medico");

        long examenPrevio = ultimoExamenId();

        Path pdf = crearArchivo(
            "gem-pf-001-11mb", "muestra-11mb.pdf", TAMANO_PDF_11MB, "%PDF-1.4\n%"
        );

        abrirNuevoExamen();
        seleccionarTipoYPaciente();
        completarCamposMedicos();
        adjuntarArchivos(1, pdf);
        enviarFormulario();

        // El examen se crea antes de intentar subir el documento
        esperarToast("Examen creado exitosamente", 20);
        esperarToast("Error al subir documentos", 30);

        long examenId = assertNuevoExamen(examenPrevio);

        assertAll("GEM-PF-001 · PDF de 11 MB",
            () -> assertEquals(
                0,
                documentos.contarDocumentos(examenId),
                "El PDF de 11MB no debió almacenarse en documentos_examen."
            ),
            () -> assertTrue(
                hayToastCon("10 MB") || hayToastCon("10MB") || hayToastCon("tamaño"),
                "INC-DIN-02: el mensaje de error no indica que se superó el máximo de 10 MB."
            )
        );
    }

    // ------------------------------------------------------------------
    // Flujo del formulario de examen
    // ------------------------------------------------------------------

    private void abrirNuevoExamen()
    {
        driver.get(BASE_URL);

        WebDriverWait wait = esperar(15);

        wait.until(ExpectedConditions.elementToBeClickable(
            By.linkText("Exámenes Médicos")
        )).click();

        By tabNuevoExamen = By.xpath(
            "//*[@role='tab' and contains(normalize-space(.), 'Nuevo Examen')]"
        );

        wait.until(ExpectedConditions.elementToBeClickable(tabNuevoExamen))
            .click();

        // El formulario solo se renderiza cuando terminan de cargar los datos
        wait.until(ExpectedConditions.visibilityOfElementLocated(
            By.cssSelector("form")
        ));
    }

    private void seleccionarTipoYPaciente()
    {
        WebDriverWait wait = esperar(20);

        // v2.0: "Tipo de Examen" es un Autocomplete (input con role=combobox)
        WebElement combo = wait.until(ExpectedConditions.elementToBeClickable(
            By.cssSelector("form input[role='combobox']")
        ));

        combo.click();
        combo.sendKeys(TIPO_EXAMEN);

        wait.until(ExpectedConditions.elementToBeClickable(By.xpath(
            "//ul[@role='listbox']/li[@role='option' and normalize-space(.)='"
                + TIPO_EXAMEN + "']"
        ))).click();

        wait.until(ExpectedConditions.invisibilityOfElementLocated(
            By.xpath("//ul[@role='listbox']")
        ));

        // "Paciente" sigue siendo un Select de MUI
        seleccionarOpcion(
            "paciente_id",
            "//ul[@role='listbox']/li[@role='option' and contains(normalize-space(.), '"
                + RUT_PACIENTE + "')]"
        );
    }

    /**
     * Abre un Select de MUI y elige una opción. Espera que el menú se elimine del
     * DOM: durante su transición de salida queda con opacity 0 y sus &lt;li&gt;
     * siguen interceptando clics.
     */
    private void seleccionarOpcion(String nombreSelect, String xpathOpcion)
    {
        WebDriverWait wait = esperar(15);

        By select = By.id("mui-component-select-" + nombreSelect);

        wait.until(ExpectedConditions.elementToBeClickable(select)).click();

        WebElement menu = wait.until(ExpectedConditions.visibilityOfElementLocated(
            By.xpath("//ul[@role='listbox']")
        ));

        wait.until(ExpectedConditions.elementToBeClickable(By.xpath(xpathOpcion)))
            .click();

        wait.until(ExpectedConditions.stalenessOf(menu));
    }

    private void completarCamposMedicos()
    {
        driver.findElement(By.name("diagnosis"))
            .sendKeys("Paciente presenta resultados dentro de los parámetros esperados.");

        driver.findElement(By.name("tratamiento"))
            .sendKeys("No requiere tratamiento.");

        driver.findElement(By.name("observaciones"))
            .sendKeys("Control médico preventivo.");

        driver.findElement(By.name("notas"))
            .sendKeys("Examen registrado mediante automatización Selenium.");
    }

    /** Adjunta uno o varios archivos y espera el toast "N archivo(s) listo(s) para subir". */
    private void adjuntarArchivos(int cantidad, Path... archivos)
    {
        adjuntarSinEsperar(archivos);

        esperar(15).until(ExpectedConditions.visibilityOfElementLocated(
            By.xpath(TOAST + "//*[contains(normalize-space(.), '" + cantidad
                + " archivo(s) listo(s) para subir')]")
        ));
    }

    private void adjuntarSinEsperar(Path... archivos)
    {
        WebElement input = driver.findElement(By.cssSelector("input[type='file']"));

        // Varios archivos en un input multiple: rutas separadas por salto de línea
        String rutas = java.util.Arrays.stream(archivos)
            .map(a -> a.toAbsolutePath().toString())
            .collect(Collectors.joining("\n"));

        try
        {
            input.sendKeys(rutas);
        }
        catch (WebDriverException e)
        {
            jsExecutor.executeScript("arguments[0].removeAttribute('accept')", input);
            input.sendKeys(rutas);
        }
    }

    private Path[] crearPdfs(String prueba, int cantidad) throws Exception
    {
        List<Path> lista = new ArrayList<>();

        for (int i = 1; i <= cantidad; i++)
            lista.add(crearArchivo(prueba, "muestra-" + i + ".pdf", TAMANO_DOC, "%PDF-1.4\n%"));

        return lista.toArray(new Path[0]);
    }

    private void enviarFormulario()
    {
        By botonCrear = By.xpath(
            "//button[@type='submit' and contains(., 'Crear Examen')]"
        );

        esperar(15).until(ExpectedConditions.elementToBeClickable(botonCrear))
            .click();
    }

    // ------------------------------------------------------------------
    // Toasts y BD
    // ------------------------------------------------------------------

    private WebDriverWait esperar(int segundos)
    {
        return new WebDriverWait(driver, Duration.ofSeconds(segundos));
    }

    private WebElement esperarToast(String texto, int segundos)
    {
        return esperar(segundos).until(ExpectedConditions.presenceOfElementLocated(
                By.xpath(TOAST + "//*[normalize-space(.)='" + texto + "']")
        ));
    }

    private boolean hayToastCon(String texto)
    {
        return !driver.findElements(
            By.xpath(TOAST + "[contains(., '" + texto + "')]")
        ).isEmpty();
    }

    private long ultimoExamenId()
    {
        return documentos.ultimoExamen(PACIENTE_ID, TIPO_EXAMEN_ID).orElse(0L);
    }

    private long assertNuevoExamen(long examenPrevio)
    {
        long examenId = ultimoExamenId();

        assertTrue(
            examenId > examenPrevio,
            "No se creó un examen nuevo para el paciente 1 y tipo 1."
        );

        return examenId;
    }
}
