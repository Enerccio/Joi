package com.github.enerccio.joi.ui.convert;

import com.github.enerccio.joi.domain.bodies.ColorGroup;
import com.github.enerccio.joi.domain.bodies.ConversionReport;
import com.github.enerccio.joi.domain.bodies.ModelCapabilities;
import com.github.enerccio.joi.domain.bodies.ModelColors;
import com.github.enerccio.joi.domain.bodies.ToggleTree;
import com.github.enerccio.joi.domain.bodies.joim.JoimMetadata;
import com.github.enerccio.joi.domain.collections.ModelFormat;
import com.github.enerccio.joi.domain.convert.ConverterException;
import com.github.enerccio.joi.domain.convert.ConverterService;
import com.github.enerccio.joi.domain.convert.ConverterWorkspace;
import com.github.enerccio.joi.domain.convert.ConverterWorkspace.State;
import com.github.enerccio.joi.domain.model.impl.Model;
import com.github.enerccio.joi.loc.A_L;
import com.github.enerccio.joi.loc.J_L;
import com.github.enerccio.joi.ui.AssistantCssStyles;
import com.github.enerccio.joi.ui.JoiCssStyles;
import com.github.enerccio.joi.ui.bodies.AppearancePanel;
import com.github.enerccio.joi.ui.bodies.ColorsPanel;
import com.github.enerccio.joi.ui.bodies.ModelViewer;
import com.github.enerccio.joi.ui.widgets.EditorSplit;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.github.enerccio.llm.commons.ui.PageLanguage;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.checkbox.CheckboxGroup;
import com.vaadin.flow.component.checkbox.CheckboxGroupVariant;
import com.vaadin.flow.component.details.Details;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Pre;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.select.Select;
import com.vaadin.flow.component.splitlayout.SplitLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.component.upload.Upload;
import com.vaadin.flow.router.BeforeEvent;
import com.vaadin.flow.router.HasDynamicTitle;
import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.OptionalParameter;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.UploadEvent;
import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code /convert}: turns an avatar into a {@code .joim} without an account. It answers on its own port only
 * ({@link ConverterPortGuard}, {@link ConverterPortFilter}); who reaches the port is not its business. The upload is a
 * {@link ConverterWorkspace}, whose random id is in the address: a page opened with it shows the same upload.
 * <p>
 * It has the parts of the model dialog that need no account: the choice of the FBX, of the meshes and of the shape keys, the log, the preview,
 * what is shown by default and what is removed.
 */
@Route(ConverterView.PATH)
@Configurable(preConstruction = true)
public class ConverterView extends VerticalLayout implements HasUrlParameter<String>, HasDynamicTitle {

    /** The address of the page. */
    public static final String PATH = "convert";

    private static final Logger log = LoggerFactory.getLogger(ConverterView.class);
    private static final int LOG_LINES = 400;

    @Autowired
    private Localization loc;

    @Autowired
    private ConverterService converter;

    private ConverterWorkspace workspace;
    private Runnable stopListening = () -> {
    };
    private boolean loading;
    private File shown;
    private String triedExpression;
    private final Deque<String> logLines = new ArrayDeque<>();

    private final Upload upload;
    private final Span message = new Span();
    private final VerticalLayout settings;
    private final TextField nameField;
    private final Div fileInfo = new Div();
    private final Select<String> fbxSelect = new Select<>();
    private final Select<Integer> textureSelect = new Select<>();
    private final CheckboxGroup<String> meshes;
    private final Span meshesHint;
    private final TextArea dropKeys;
    private final TextArea bakeKeys;
    private final VerticalLayout conversion;
    private final Button convertButton;
    private final Span status = new Span();
    private final Div summary = new Div();
    private final Anchor joim;
    private final Anchor report;
    private final Button deleteButton;
    private final Pre logView = new Pre();
    private final Details logDetails;
    private final VerticalLayout abilities;
    private final Div expressions = new Div();
    private final VerticalLayout toggles = new VerticalLayout();
    private final VerticalLayout removedSection;
    private final Div removed = new Div();
    private final Span previewInfo = new Span();
    private final ModelViewer viewer = new ModelViewer();
    private ColorsPanel colors;
    /** The row of each toggle, by its id. */
    private final Map<String, HorizontalLayout> rowOfToggle = new HashMap<>();
    private final SplitLayout split;

    public ConverterView() {
        // nobody is logged in: the page in the browser's language
        PageLanguage.applyBrowserLanguage(UI.getCurrent(), loc);
        addClassName(AssistantCssStyles.CONVERTER_VIEW);
        setPadding(false);
        setSpacing(false);
        setWidthFull();

        upload = new Upload(this::receive);
        upload.setMaxFiles(1);
        upload.setAcceptedFileTypes(".unitypackage", ".zip", ".fbx", ".vrm");
        if (converter.getMaxUpload() < Integer.MAX_VALUE) {
            upload.setMaxFileSize((int) converter.getMaxUpload());
        }
        upload.addFileRejectedListener(e -> Notification.error(tooLarge()));
        upload.setWidthFull();
        Span hint = hint(String.format(loc.getValue(A_L.MSG_CONVERTER_HINT), converter.getIdleMinutes()));

        nameField = new TextField(loc.getValue(L.LABEL_NAME));
        nameField.setWidthFull();
        nameField.addValueChangeListener(e -> changed(e.isFromClient(), model -> model.setName(StringUtils.trimToNull(e.getValue()))));

        fbxSelect.setLabel(loc.getValue(J_L.LABEL_AVATAR_FBX));
        fbxSelect.setWidthFull();
        fbxSelect.addValueChangeListener(e -> {
            // not when the page itself sets it, in showSettings
            if (e.isFromClient() && !loading && e.getValue() != null) {
                changed(true, model -> {
                    model.setConvertFbx(e.getValue());
                    // the meshes of another FBX are other meshes
                    model.setRemoveMeshes(List.of());
                    model.setConversionReport(null);
                });
                showSettings();
            }
        });
        textureSelect.setLabel(loc.getValue(J_L.LABEL_MAX_TEXTURE_SIZE));
        textureSelect.setItems(1024, 2048, 4096, 8192);
        textureSelect.setWidthFull();
        textureSelect.addValueChangeListener(e -> changed(e.isFromClient(), model -> model.setMaxTextureSize(e.getValue())));
        meshes = new CheckboxGroup<>(loc.getValue(J_L.LABEL_MESHES));
        meshes.addThemeVariants(CheckboxGroupVariant.LUMO_VERTICAL);
        meshes.addValueChangeListener(e -> changed(e.isFromClient(), model ->
                model.setRemoveMeshes(reported(model).stream().map(ConversionReport.Mesh::name).filter(name -> !e.getValue().contains(name)).toList())));
        meshesHint = hint(loc.getValue(J_L.MSG_MESHES_HINT));
        dropKeys = keys(J_L.LABEL_DROP_SHAPE_KEYS, Model::setDropShapeKeys);
        bakeKeys = keys(J_L.LABEL_BAKE_SHAPE_KEYS, Model::setBakeShapeKeys);
        VerticalLayout keys = column(dropKeys, bakeKeys);
        Details keysDetails = new Details(loc.getValue(J_L.LABEL_SHAPE_KEYS), keys);
        keysDetails.setWidthFull();
        convertButton = new Button(loc.getValue(J_L.LABEL_CONVERT), e -> convert());
        convertButton.setThemeName("primary");
        conversion = column(new H4(loc.getValue(J_L.LABEL_CONVERSION)), fbxSelect, textureSelect, keysDetails, meshes, meshesHint);

        summary.addClassName(CssStyles.HINT_TEXT);
        joim = download(A_L.LABEL_CONVERTER_DOWNLOAD, true, event -> {
            ConverterWorkspace current = workspace;
            DownloadHandler.forFile(current.writeJoim(), JoimMetadata.fileName(current.getModel().getName())).handleDownloadRequest(event);
        });
        report = download(A_L.LABEL_CONVERTER_REPORT, false, event ->
                DownloadHandler.forFile(converter.writeReport(workspace), "conversion-report.zip").handleDownloadRequest(event));
        ((Button) report.getChildren().findFirst().orElseThrow()).setTooltipText(loc.getValue(A_L.MSG_CONVERTER_REPORT_HINT));
        Button link = new Button(loc.getValue(A_L.LABEL_CONVERTER_COPY_LINK), e -> copyLink());
        link.setTooltipText(loc.getValue(A_L.MSG_CONVERTER_LINK_HINT));
        deleteButton = new Button(loc.getValue(A_L.LABEL_CONVERTER_DELETE), e -> converter.delete(workspace));
        deleteButton.addThemeVariants(ButtonVariant.LUMO_ERROR);
        Div actions = new Div(convertButton, joim, report, link, deleteButton);
        actions.addClassName(AssistantCssStyles.CONVERTER_ACTIONS);

        logView.addClassName(JoiCssStyles.CONVERSION_LOG);
        logDetails = new Details(loc.getValue(J_L.LABEL_LOG), logView);
        logDetails.setWidthFull();

        expressions.addClassName(JoiCssStyles.EXPRESSION_BUTTONS);
        toggles.setPadding(false);
        toggles.setSpacing(false);
        removed.addClassName(JoiCssStyles.EXPRESSION_BUTTONS);
        removedSection = column(new Span(loc.getValue(J_L.LABEL_REMOVED_TOGGLES)), removed);
        abilities = column(new Span(loc.getValue(J_L.LABEL_EXPRESSIONS)), expressions, new Span(loc.getValue(J_L.LABEL_TOGGLES)), toggles, removedSection);

        colors = new ColorsPanel(J_L.MSG_MODEL_COLORS_HINT, viewer::setColors, own -> {
            workspace.touch();
            workspace.getModel().setColorMap(own);
        }, groups -> {
            workspace.touch();
            workspace.getModel().setColorGroups(ColorGroup.toJson(groups));
        });
        Span pick = hint(loc.getValue(J_L.MSG_PICK_HINT));
        abilities.addComponentAsFirst(pick);
        settings = column(nameField, fileInfo, status, actions, summary, logDetails, conversion, abilities, colors.create());
        VerticalLayout sidebar = column(hint, upload, message, settings);
        sidebar.addClassName(JoiCssStyles.MODEL_SIDEBAR);

        previewInfo.addClassName(CssStyles.HINT_TEXT);
        viewer.setSizeFull();
        viewer.addInfoListener(e -> {
            previewInfo.setText(String.format("%,d triangles · %d meshes · %d materials", e.getTriangles(), e.getMeshes(), e.getMaterials()));
            if (workspace != null) {
                viewer.setToggles(AppearancePanel.defaultToggles(workspace.getModel()));
                viewer.setColors(ModelColors.of(workspace.getModel()));
            }
        });
        viewer.addPickedListener(e -> {
            ModelCapabilities read = workspace == null ? null : ModelCapabilities.fromJson(workspace.getModel().getCapabilities());
            ModelViewer.mark(rowOfToggle, read == null ? List.of() : e.toggles(workspace.getModel().kept(read).toggles()));
            colors.pick(e.getMaterial());
        });
        viewer.addErrorListener(e -> previewInfo.setText(e.getMessage()));
        VerticalLayout preview = new VerticalLayout(previewInfo, viewer);
        preview.setPadding(false);
        preview.setSpacing(false);
        preview.addClassName(JoiCssStyles.MODEL_VIEWER);
        preview.setFlexGrow(1, viewer);

        split = EditorSplit.create(sidebar, preview, "joi.converter.split");
        add(new H3(loc.getValue(A_L.LABEL_CONVERTER)), split);
        show(null);
    }

    @Override
    public String getPageTitle() {
        return "Joi · " + loc.getValue(A_L.LABEL_CONVERTER);
    }

    @Override
    public void setParameter(BeforeEvent event, @OptionalParameter String id) {
        ConverterWorkspace found = converter.find(id);
        show(found);
        if (id != null && found == null) {
            tell(loc.getValue(A_L.MSG_CONVERTER_GONE));
        }
    }

    @Override
    protected void onDetach(DetachEvent event) {
        stopListening.run();
        super.onDetach(event);
    }

    // --- the upload ---

    /** Takes the file of the upload, in the thread of its request: the page is not locked meanwhile. */
    private void receive(UploadEvent event) {
        UI ui = event.getUI();
        try {
            ConverterWorkspace uploaded = converter.upload(event.getFileName(), event.getInputStream());
            ui.access(() -> {
                ConverterWorkspace before = workspace;
                upload.clearFileList();
                show(uploaded);
                ui.getPage().getHistory().replaceState(null, PATH + "/" + uploaded.getId());
                if (before != null && !before.isDeleted()) {
                    converter.delete(before);
                }
            });
        } catch (ConverterException e) {
            event.reject(e.getMessage());
            ui.access(() -> {
                upload.clearFileList();
                Notification.error(text(e));
            });
        } catch (IOException | RuntimeException e) {
            log.warn("An upload of the converter page failed: {}", e.toString());
            event.reject();
            ui.access(() -> {
                upload.clearFileList();
                Notification.error(loc.getValue(A_L.MSG_CONVERTER_UPLOAD_FAILED));
            });
        }
    }

    private String text(ConverterException e) {
        return switch (e.reason()) {
            case TOO_LARGE -> tooLarge();
            case FULL -> loc.getValue(A_L.MSG_CONVERTER_FULL);
            case QUEUE_FULL -> loc.getValue(A_L.MSG_CONVERTER_QUEUE_FULL);
            case NOT_A_MODEL -> loc.getValue(A_L.MSG_CONVERTER_NOT_A_MODEL);
            case UNREADABLE -> loc.getValue(J_L.MSG_3D_MODEL_UNREADABLE);
        };
    }

    private String tooLarge() {
        return String.format(loc.getValue(A_L.MSG_CONVERTER_TOO_LARGE), FileUtils.byteCountToDisplaySize(converter.getMaxUpload()));
    }

    private void convert() {
        try {
            converter.convert(workspace);
        } catch (ConverterException e) {
            Notification.error(text(e));
        }
    }

    // --- what is shown ---

    /** Shows the upload, or that there is none. */
    private void show(ConverterWorkspace next) {
        stopListening.run();
        workspace = next;
        tell("");
        stopListening = next == null ? () -> {
        } : listen(next);
        logLines.clear();
        if (next != null) {
            logLines.addAll(next.getLog());
        }
        logView.setText(String.join("\n", logLines));
        refresh();
    }

    private void tell(String text) {
        message.setText(text);
        message.setVisible(!text.isEmpty());
    }

    private Runnable listen(ConverterWorkspace of) {
        UI ui = UI.getCurrent();
        return of.listen(new ConverterWorkspace.Listener() {
            @Override
            public void line(String line) {
                ui.access(() -> {
                    if (workspace == of) {
                        appendLog(line);
                    }
                });
            }

            @Override
            public void changed() {
                ui.access(() -> {
                    if (workspace != of) {
                        return;
                    }
                    if (of.isDeleted()) {
                        show(null);
                        tell(loc.getValue(A_L.MSG_CONVERTER_GONE));
                        ui.getPage().getHistory().replaceState(null, PATH);
                    } else {
                        refresh();
                    }
                });
            }
        });
    }

    private void appendLog(String line) {
        logLines.addLast(line);
        while (logLines.size() > LOG_LINES) {
            logLines.removeFirst();
        }
        logView.setText(String.join("\n", logLines));
    }

    private void refresh() {
        boolean has = workspace != null;
        settings.setVisible(has);
        upload.setUploadButton(new Button(loc.getValue(has ? A_L.LABEL_CONVERTER_UPLOAD_OTHER : A_L.LABEL_CONVERTER_UPLOAD)));
        if (!has) {
            preview(null);
            return;
        }
        Model model = workspace.getModel();
        State state = workspace.getState();
        fileInfo.setText(model.getFileName() + " · " + FileUtils.byteCountToDisplaySize(model.getFileSize()));
        if (state == State.WAITING) {
            logLines.clear();
            logView.setText("");
        }
        showSettings();
        // what to press next: convert, or take what came out
        convertButton.setThemeName(workspace.getVrm() == null ? "primary" : "");
        status.setVisible(state != State.NEW);
        status.setText(switch (state) {
            case NEW -> "";
            case WAITING -> converter.ahead(workspace) == 0 ? loc.getValue(A_L.MSG_CONVERTER_NEXT)
                    : String.format(loc.getValue(A_L.MSG_CONVERTER_WAITING), converter.ahead(workspace));
            case RUNNING -> loc.getValue(A_L.MSG_CONVERTER_RUNNING);
            case DONE -> model.getFormat() == ModelFormat.VRM && model.fbxToConvert() == null ? loc.getValue(J_L.MSG_ALREADY_VRM)
                    : String.format(loc.getValue(A_L.MSG_CONVERTER_DONE), FileUtils.byteCountToDisplaySize(workspace.getVrm().length()));
            case FAILED -> String.format(loc.getValue(J_L.MSG_CONVERSION_FAILED), workspace.getError()) + " "
                    + loc.getValue(A_L.MSG_CONVERTER_FAILED_KEPT);
        });
        showSummary();
        joim.setVisible(workspace.getVrm() != null && !state.busy());
        report.setVisible(state == State.FAILED || state == State.DONE && model.getConversionReport() != null);
        logDetails.setVisible(!workspace.getLog().isEmpty() || state.busy());
        if (state == State.FAILED) {
            logDetails.setOpened(true);
        }
        abilities.setVisible(workspace.getVrm() != null && !state.busy());
        if (abilities.isVisible()) {
            showAbilities();
        } else {
            colors.show(List.of(), List.of(), Map.of(), Map.of());
        }
        preview(state.busy() ? shown : workspace.getVrm());
    }

    private void showSettings() {
        Model model = workspace.getModel();
        boolean idle = !workspace.getState().busy();
        loading = true;
        try {
            nameField.setValue(StringUtils.defaultString(model.getName()));
            conversion.setVisible(model.fbxToConvert() != null);
            fbxSelect.setItems(model.getFbxFiles());
            fbxSelect.setValue(model.fbxToConvert());
            fbxSelect.setVisible(model.getFbxFiles().size() > 1);
            textureSelect.setValue(model.getMaxTextureSize() == null ? 2048 : model.getMaxTextureSize());
            dropKeys.setValue(String.join("\n", model.getDropShapeKeys()));
            bakeKeys.setValue(String.join("\n", model.getBakeShapeKeys()));
            List<ConversionReport.Mesh> known = reported(model);
            meshes.setItems(known.stream().map(ConversionReport.Mesh::name).toList());
            meshes.setItemLabelGenerator(name -> known.stream().filter(m -> m.name().equals(name)).findFirst()
                    .map(m -> String.format("%s (%,d)", m.name(), m.triangles())).orElse(name));
            Set<String> kept = new LinkedHashSet<>(known.stream().map(ConversionReport.Mesh::name).toList());
            kept.removeAll(model.getRemoveMeshes());
            meshes.setValue(kept);
            meshes.setVisible(!known.isEmpty());
            meshesHint.setVisible(known.isEmpty());
            for (var field : List.of(nameField, fbxSelect, textureSelect, meshes, dropKeys, bakeKeys, convertButton)) {
                field.setEnabled(idle);
            }
            convertButton.setVisible(model.fbxToConvert() != null);
            convertButton.setText(loc.getValue(workspace.getVrm() == null ? J_L.LABEL_CONVERT : J_L.LABEL_CONVERT_AGAIN));
        } finally {
            loading = false;
        }
    }

    private void showSummary() {
        summary.removeAll();
        ConversionReport read = workspace.getState() == State.DONE ? ConversionReport.parse(workspace.getModel().getConversionReport()) : null;
        if (read == null) {
            return;
        }
        if (read.triangles() != null && read.triangles() > 0) {
            summary.add(new Div(String.format(loc.getValue(J_L.MSG_CONVERSION_SUMMARY), read.triangles(),
                    (int) read.materials().stream().filter(m -> m.unity() != null).count(), read.materials().size(),
                    (int) read.materials().stream().filter(ConversionReport.Material::textured).count(), read.expressions().size(),
                    read.springs() == null ? 0 : read.springs())));
        }
        if (!read.humanoidMissing().isEmpty()) {
            summary.add(new Div(String.format(loc.getValue(J_L.MSG_MISSING_BONES), String.join(", ", read.humanoidMissing()))));
        }
        read.warnings().forEach(warning -> summary.add(new Div(warning)));
    }

    /** The expressions to try, the parts to show by default or to remove. */
    private void showAbilities() {
        expressions.removeAll();
        toggles.removeAll();
        removed.removeAll();
        rowOfToggle.clear();
        triedExpression = null;
        Model model = workspace.getModel();
        colors.show(ModelColors.materials(model, workspace.getVrm()), model.colorGroups(), ModelColors.author(model), model.colorMap());
        ModelCapabilities read = ModelCapabilities.fromJson(model.getCapabilities());
        if (read == null) {
            abilities.setVisible(false);
            return;
        }
        for (ModelCapabilities.Expression expression : read.expressions()) {
            Button button = new Button(expression.name(), e -> tryExpression(expression.name()));
            button.addThemeVariants(ButtonVariant.LUMO_SMALL);
            expressions.add(button);
        }
        ToggleTree tree = ToggleTree.of(model, read);
        for (ModelCapabilities.Toggle toggle : model.kept(read).toggles()) {
            Checkbox shownByDefault = new Checkbox(title(toggle), model.shownByDefault(toggle));
            shownByDefault.setTooltipText(loc.getValue(J_L.MSG_SHOWN_BY_DEFAULT_HINT));
            shownByDefault.addValueChangeListener(e -> setDefault(toggle, e.getValue()));
            Button remove = new Button(loc.getValue(J_L.LABEL_REMOVE_TOGGLE), e -> setRemoved(toggle.id(), true));
            remove.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_TERTIARY);
            remove.setTooltipText(loc.getValue(J_L.MSG_REMOVE_TOGGLE_HINT));
            HorizontalLayout row = new HorizontalLayout(shownByDefault, remove);
            row.setWidthFull();
            row.setAlignItems(FlexComponent.Alignment.CENTER);
            row.setFlexGrow(1, shownByDefault);
            if (tree.depth(toggle.id()) > 0) {
                row.addClassName(JoiCssStyles.TOGGLE_DEPTH + Math.min(3, tree.depth(toggle.id())));
            }
            toggles.add(row);
            rowOfToggle.put(toggle.id(), row);
        }
        for (ModelCapabilities.Toggle toggle : read.toggles()) {
            if (model.getRemovedToggles().contains(toggle.id())) {
                Button putBack = new Button(title(toggle), e -> setRemoved(toggle.id(), false));
                putBack.addThemeVariants(ButtonVariant.LUMO_SMALL);
                putBack.setTooltipText(String.format(loc.getValue(J_L.MSG_PUT_BACK_TOGGLE_HINT), title(toggle)));
                removed.add(putBack);
            }
        }
        removedSection.setVisible(removed.getComponentCount() > 0);
    }

    private static String title(ModelCapabilities.Toggle toggle) {
        return toggle.key() == null ? toggle.mesh() : toggle.mesh() + " / " + toggle.key();
    }

    private void tryExpression(String name) {
        boolean clear = name.equals(triedExpression);
        viewer.setExpression(name, clear ? 0 : 1);
        triedExpression = clear ? null : name;
    }

    private void setDefault(ModelCapabilities.Toggle toggle, boolean isShown) {
        workspace.touch();
        Model model = workspace.getModel();
        Map<String, Boolean> state = new HashMap<>(model.defaultStateMap());
        if (isShown == toggle.shown()) {
            state.remove(toggle.id());
        } else {
            state.put(toggle.id(), isShown);
        }
        model.setDefaultStateMap(state);
        viewer.setToggles(AppearancePanel.defaultToggles(model));
    }

    private void setRemoved(String id, boolean isRemoved) {
        workspace.touch();
        Model model = workspace.getModel();
        List<String> ids = new ArrayList<>(model.getRemovedToggles());
        ids.remove(id);
        if (isRemoved) {
            ids.add(id);
        }
        model.setRemovedToggles(ids);
        showAbilities();
        viewer.setToggles(AppearancePanel.defaultToggles(model));
    }

    /** Shows the VRM, unless it is the one that is shown. */
    private void preview(File vrm) {
        if (vrm == null) {
            viewer.clear();
            previewInfo.setText("");
        } else if (!vrm.equals(shown)) {
            viewer.show(vrm, ModelFormat.VRM, null);
        }
        shown = vrm;
        split.setClassName(AssistantCssStyles.CONVERTER_NO_PREVIEW, vrm == null);
    }

    private void copyLink() {
        UI ui = UI.getCurrent();
        workspace.touch();
        // the address the browser sees: a proxy may give the page another than the server knows
        ui.getPage().fetchCurrentURL(url -> JavascriptLibrary.copyToClipboard(ui.getPage(), url.toString(), copied -> {
            if (copied) {
                Notification.success(loc.getValue(A_L.MSG_CONVERTER_LINK_COPIED));
            }
        }));
    }

    // --- the parts ---

    private void changed(boolean byUser, java.util.function.Consumer<Model> change) {
        if (!loading && byUser && workspace != null && !workspace.getState().busy()) {
            workspace.touch();
            change.accept(workspace.getModel());
        }
    }

    private TextArea keys(J_L label, java.util.function.BiConsumer<Model, List<String>> set) {
        TextArea area = new TextArea(loc.getValue(label));
        area.setWidthFull();
        area.addValueChangeListener(e -> changed(e.isFromClient(), model -> set.accept(model,
                Arrays.stream(e.getValue().split("\\R")).map(String::strip).filter(s -> !s.isEmpty()).toList())));
        return area;
    }

    private static List<ConversionReport.Mesh> reported(Model model) {
        ConversionReport read = ConversionReport.parse(model.getConversionReport());
        return read == null ? List.of() : read.meshes();
    }

    private Anchor download(A_L label, boolean primary, DownloadHandler handler) {
        Button button = new Button(loc.getValue(label));
        if (primary) {
            button.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        }
        Anchor anchor = new Anchor(handler, "");
        anchor.add(button);
        anchor.setRouterIgnore(true);
        return anchor;
    }

    private static Span hint(String text) {
        Span span = new Span(text);
        span.addClassName(CssStyles.HINT_TEXT);
        return span;
    }

    private static VerticalLayout column(Component... parts) {
        VerticalLayout column = new VerticalLayout(parts);
        column.setPadding(false);
        return column;
    }

    // --- for tests ---

    /** Shows the upload, for tests. */
    void showForTest(ConverterWorkspace of) {
        show(of);
    }

    /** What the state says, for tests. */
    String getStatus() {
        return status.getText();
    }

    /** The rows of the parts, for tests. */
    VerticalLayout getToggles() {
        return toggles;
    }

    /** The download of the .joim, for tests. */
    Anchor getJoim() {
        return joim;
    }
}
