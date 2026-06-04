package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Json;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Pre;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.markdown.Markdown;
import com.vaadin.flow.component.progressbar.ProgressBar;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

/**
 * Step-by-step walkthrough of an MCP-enabled request. Drives the shared
 * {@link WalkthroughEngine} either one phase per click or, via "Run to End",
 * through every remaining phase automatically.
 */
@Route(value = "mcp-walkthrough", layout = MainLayout.class)
@PageTitle("MCP Server — Step by Step")
public final class WalkthroughView extends Div implements HasLogger {

    private static final ObjectMapper PRETTY = Json.mapper()
            .copy()
            .enable(SerializationFeature.INDENT_OUTPUT);

    private static final long AUTO_RUN_PAUSE_MS = 350;

    private final SessionServices services = SessionServices.get();
    private final WalkthroughEngine engine = services.engine();
    private final Sidebar dataPanel = new Sidebar(services.pantry(), services.profile());

    private final TextArea questionInput = new TextArea();
    private final Button beginButton = new Button("Begin walkthrough");
    private final Button resetButton = new Button("Reset");
    private final Button runToEndButton = new Button("Run to End");
    private final Div trackContainer = new Div();

    private WalkthroughState state;
    private WalkthroughPhase.ModelQuery latestModelQuery;
    private volatile boolean phaseInFlight;
    private volatile boolean autoRunning;
    private volatile boolean runActive;

    private final java.util.List<PhaseStat> phaseStats = new java.util.ArrayList<>();
    private java.time.Instant runStartedAt;

    /**
     * Per-phase stats captured for the summary card. {@code sizeLabel} is the
     * unit hint shown next to {@code sizeValue} (e.g. "tools", "chars").
     */
    private record PhaseStat(String label, String colorClass,
                             java.time.Duration duration,
                             long sizeValue, String sizeLabel) {}

    public WalkthroughView() {
        addClassName("recipe-shell");
        addClassName("recipe-walkthrough");
        setSizeFull();

        Div body = new Div(buildTrack(), dataPanel);
        body.addClassName("recipe-body");
        body.setSizeFull();
        add(body);

        configureControls();
    }

    // ---------------------------------------------------------------- layout

    private Div buildTrack() {
        Div main = new Div();
        main.addClassName("recipe-main");

        Div title = new Div(new Icon(VaadinIcon.SPLIT_H), new H2("MCP Server — Step by Step"));
        title.addClassName("recipe-walkthrough__title");

        Span subtitle = new Span(
                "Observe every phase of an MCP-enabled request. The data panel "
                        + "on the right reflects what the model can read; the "
                        + "track below grows one card per step.");
        subtitle.addClassName("recipe-card__subtitle");

        Div promptCard = new Div();
        promptCard.addClassNames("recipe-card", "recipe-card--question");

        Span promptTitle = new Span(new Icon(VaadinIcon.QUESTION_CIRCLE_O),
                new Span("Prompt"));
        promptTitle.addClassName("recipe-card__title");

        questionInput.setPlaceholder(
                "e.g. Which dinner can I make tonight using items in my pantry?");
        questionInput.setWidthFull();
        questionInput.setMinHeight("84px");
        questionInput.setMaxHeight("180px");
        questionInput.setClearButtonVisible(true);

        Div promptBar = new Div(questionInput, beginButton, resetButton);
        promptBar.addClassName("recipe-walkthrough__prompt-bar");

        promptCard.add(promptTitle, subtitle, promptBar);

        trackContainer.addClassName("recipe-walkthrough__track");

        Div runBar = new Div(runToEndButton);
        runBar.addClassName("recipe-walkthrough__run-bar");

        main.add(title, promptCard, trackContainer, runBar);
        return main;
    }

    private void configureControls() {
        beginButton.setIcon(new Icon(VaadinIcon.PLAY));
        beginButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_LARGE);
        beginButton.addClickListener(ev -> beginRun());

        resetButton.setIcon(new Icon(VaadinIcon.ERASER));
        resetButton.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
        resetButton.addClickListener(ev -> resetRun());
        resetButton.setEnabled(false);

        runToEndButton.setIcon(new Icon(VaadinIcon.FAST_FORWARD));
        runToEndButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        runToEndButton.addClickListener(ev -> runToEnd());
        runToEndButton.setEnabled(false);
    }

    // ---------------------------------------------------------------- driver

    private void beginRun() {
        String prompt = questionInput.getValue();
        if (prompt == null || prompt.isBlank()) return;

        resetTrack();
        state = engine.startRun(Prompts.SYSTEM_MCP, prompt);
        latestModelQuery = null;
        runActive = true;
        phaseInFlight = false;
        phaseStats.clear();
        runStartedAt = java.time.Instant.now();
        beginButton.setEnabled(false);
        questionInput.setReadOnly(true);
        resetButton.setEnabled(true);
        updateRunToEndAvailability();

        renderInitialCard((WalkthroughPhase.Initial) state.currentPhase(),
                this::advanceToCatalog);
    }

    private void resetRun() {
        if (autoRunning && phaseInFlight) return;
        autoRunning = false;
        resetTrack();
        state = null;
        latestModelQuery = null;
        runActive = false;
        phaseInFlight = false;
        phaseStats.clear();
        runStartedAt = null;
        questionInput.setReadOnly(false);
        beginButton.setEnabled(true);
        resetButton.setEnabled(false);
        runToEndButton.setEnabled(false);
    }

    private void resetTrack() {
        trackContainer.removeAll();
    }

    private void updateRunToEndAvailability() {
        boolean canRun = runActive
                && !phaseInFlight
                && state != null
                && !(state.currentPhase() instanceof WalkthroughPhase.FinalAnswer);
        runToEndButton.setEnabled(canRun);
    }

    // ---------------------------------------------------------------- phases

    private void advanceToCatalog() {
        removePendingNextButton();
        java.time.Instant t0 = java.time.Instant.now();
        WalkthroughPhase.ToolCatalog catalog = engine.fetchToolCatalogue(state);
        phaseStats.add(new PhaseStat("2. Tool catalogue", "catalog",
                java.time.Duration.between(t0, java.time.Instant.now()),
                catalog.toolNames().size(), "tools"));
        renderToolCatalogCard(catalog, this::advanceToModelQuery);
        afterSyncPhaseComplete();
    }

    private void advanceToModelQuery() {
        removePendingNextButton();
        phaseInFlight = true;
        updateRunToEndAvailability();
        UI ui = UI.getCurrent();
        Div card = newCard("running", "recipe-card--model");
        int nextIter = state.iteration() + 1;
        Span chip = makeChip("recipe-chip--model", VaadinIcon.MAGIC,
                "3." + nextIter + " Model query");
        Span subtitle = makeSubtitle(
                "Sending the accumulated conversation to the model and streaming "
                        + "back the reply. The request payload below is exactly "
                        + "what hits Ollama; tool calls (if any) appear once the "
                        + "stream ends.");

        // Snapshot the messages array BEFORE the engine call so the user can
        // see precisely what was sent on this iteration (system, user, any
        // prior assistant + tool results from previous iterations).
        Div requestSection = buildRequestPayloadSection(
                new java.util.ArrayList<>(state.messages()), state.toolsArray());

        Div streamDiv = new Div();
        streamDiv.addClassName("recipe-walkthrough__stream");
        ProgressBar progress = new ProgressBar();
        progress.setIndeterminate(true);
        progress.addClassName("recipe-walkthrough__progress");
        Div progressWrap = new Div(progress);
        progressWrap.addClassName("recipe-walkthrough__progress-wrap");

        Span replyLabel = makeSectionLabel(VaadinIcon.PAPERPLANE,
                "Streaming reply from model");

        StringBuilder buffer = new StringBuilder();
        Div header = headerRow(chip);
        Div description = makeDescription();
        Div result = new Div(requestSection, replyLabel, progressWrap, streamDiv);
        result.addClassName("recipe-card__result");
        card.add(header, subtitle, result, description);
        trackContainer.add(card);

        java.time.Instant t0 = java.time.Instant.now();
        int iterationLabel = nextIter;
        Thread.startVirtualThread(() -> {
            try {
                WalkthroughPhase.ModelQuery query = engine.runModelQuery(state,
                        chunk -> ui.access(() -> {
                            buffer.append(chunk);
                            streamDiv.setText(buffer.toString());
                        }));
                java.time.Duration elapsed = java.time.Duration.between(t0,
                        java.time.Instant.now());
                try {
                    ui.access(() -> {
                        phaseStats.add(new PhaseStat(
                                "3." + iterationLabel + " Model query",
                                "model",
                                elapsed,
                                buffer.length(),
                                "chars"));
                        finishModelQueryCard(card, description, result,
                                streamDiv, progressWrap, query, buffer.toString());
                    });
                } catch (UIDetachedException ignored) {
                }
            } catch (Exception e) {
                logger().warn("Model query failed", e);
                try {
                    ui.access(() -> markCardError(card, description, progressWrap,
                            e.getMessage()));
                } catch (UIDetachedException ignored) {
                }
            }
        });
    }

    private void finishModelQueryCard(Div card, Div description,
                                      Div result, Div streamDiv,
                                      Div progressWrap,
                                      WalkthroughPhase.ModelQuery query,
                                      String streamedText) {
        latestModelQuery = query;
        result.remove(progressWrap);
        card.removeClassName("running");

        description.removeAll();
        description.add(makeDescriptionLabel("Description"));
        description.add(new Div(new Span(query.description())));

        if (query.toolCalls().isEmpty()) {
            result.remove(streamDiv);
            Markdown rendered = new Markdown(streamedText.isBlank() ? "_(no text)_" : streamedText);
            rendered.addClassName("recipe-walkthrough__rendered");
            result.add(rendered);
            phaseInFlight = false;
            // The streamed text is already rendered as Markdown here, so the
            // dedicated "final answer" card would be redundant. Skip straight
            // into the run-summary card with timing + token stats.
            if (autoRunning) {
                scheduleAutoContinue();
            } else {
                scheduleAutoSummaryAdvance();
            }
        } else {
            if (streamedText.isBlank()) {
                streamDiv.setText("(no text emitted; the model went straight to tool calls)");
                streamDiv.addClassName("recipe-walkthrough__stream--empty");
            }
            Div toolsBox = new Div();
            toolsBox.addClassName("recipe-walkthrough__pending-tools");
            Span toolsTitle = new Span(new Icon(VaadinIcon.COG), new Span(
                    "Requested " + query.toolCalls().size() + " tool call"
                            + (query.toolCalls().size() == 1 ? "" : "s")));
            toolsTitle.addClassName("recipe-walkthrough__pending-tools-title");
            toolsBox.add(toolsTitle);
            for (WalkthroughPhase.PendingToolCall c : query.toolCalls()) {
                toolsBox.add(buildPendingCallRow(c));
            }
            result.add(toolsBox);
            phaseInFlight = false;
            if (autoRunning) {
                scheduleAutoContinue();
            } else {
                addNextButton(card, query.nextActionLabel(), this::advanceToToolExecution);
                updateRunToEndAvailability();
            }
        }
    }

    private Div buildPendingCallRow(WalkthroughPhase.PendingToolCall c) {
        Div row = new Div();
        row.addClassName("recipe-walkthrough__pending-row");
        Span name = new Span(c.name() + "(...)");
        name.addClassName("recipe-walkthrough__tool-name");
        Pre args = new Pre(prettyJson(c.argumentsJson()));
        args.addClassName("recipe-walkthrough__json");
        row.add(name, args);
        return row;
    }

    private void advanceToToolExecution() {
        removePendingNextButton();
        if (latestModelQuery == null || latestModelQuery.toolCalls().isEmpty()) return;
        phaseInFlight = true;
        updateRunToEndAvailability();

        UI ui = UI.getCurrent();
        WalkthroughPhase.ModelQuery query = latestModelQuery;
        Div card = newCard("running", "recipe-card--tools");
        boolean parallel = query.toolCalls().size() > 1;
        Span chip = makeChip("recipe-chip--tools", VaadinIcon.COGS,
                "4." + state.iteration() + " Tool execution"
                        + (parallel ? " (parallel)" : ""));
        Span subtitle = makeSubtitle(parallel
                ? "Running " + query.toolCalls().size() + " tools concurrently on "
                        + "virtual threads. Each lane resolves independently."
                : "Running the requested tool on a virtual thread.");
        Div header = headerRow(chip);
        if (parallel) header.add(makeParallelMarker(query.toolCalls().size()));

        Div lanes = new Div();
        lanes.addClassName("recipe-walkthrough__lanes");
        if (parallel) lanes.addClassName("recipe-walkthrough__lanes--parallel");

        for (WalkthroughPhase.PendingToolCall c : query.toolCalls()) {
            lanes.add(buildLaneRunning(c));
        }
        ProgressBar progress = new ProgressBar();
        progress.setIndeterminate(true);
        progress.addClassName("recipe-walkthrough__progress");
        Div progressWrap = new Div(progress);
        progressWrap.addClassName("recipe-walkthrough__progress-wrap");

        Div result = new Div(progressWrap, lanes);
        result.addClassName("recipe-card__result");
        Div description = makeDescription();
        card.add(header, subtitle, result, description);
        trackContainer.add(card);

        java.time.Instant t0 = java.time.Instant.now();
        int iterationLabel = state.iteration();
        Thread.startVirtualThread(() -> {
            try {
                WalkthroughPhase.ToolExecution exec = engine.executeTools(state, query);
                java.time.Duration elapsed = java.time.Duration.between(t0,
                        java.time.Instant.now());
                try {
                    ui.access(() -> {
                        phaseStats.add(new PhaseStat(
                                "4." + iterationLabel + " Tool execution",
                                "tools",
                                elapsed,
                                exec.outcomes().size(),
                                exec.outcomes().size() == 1 ? "tool" : "tools"));
                        finishToolExecutionCard(card, description,
                                result, lanes, progressWrap, exec);
                    });
                } catch (UIDetachedException ignored) {
                }
            } catch (Exception e) {
                logger().warn("Tool execution failed", e);
                try {
                    ui.access(() -> markCardError(card, description, progressWrap,
                            e.getMessage()));
                } catch (UIDetachedException ignored) {
                }
            }
        });
    }

    private Div buildLaneRunning(WalkthroughPhase.PendingToolCall c) {
        Div lane = new Div();
        lane.addClassName("recipe-walkthrough__lane");
        lane.addClassName("recipe-walkthrough__lane--running");
        Span name = new Span(c.name() + "(...)");
        name.addClassName("recipe-walkthrough__tool-name");
        Pre args = new Pre(prettyJson(c.argumentsJson()));
        args.addClassName("recipe-walkthrough__json");
        Span pending = new Span("Awaiting MCP response...");
        pending.addClassName("recipe-walkthrough__pending");
        lane.add(name, args, pending);
        return lane;
    }

    private void finishToolExecutionCard(Div card, Div description,
                                         Div result, Div lanes,
                                         Div progressWrap,
                                         WalkthroughPhase.ToolExecution exec) {
        result.remove(progressWrap);
        card.removeClassName("running");
        lanes.removeAll();
        for (WalkthroughPhase.ToolOutcome oc : exec.outcomes()) {
            lanes.add(buildLaneResolved(oc));
        }

        description.removeAll();
        description.add(makeDescriptionLabel("Description"));
        description.add(new Div(new Span(exec.description())));

        dataPanel.refreshGrid();
        dataPanel.refreshProfileForm();

        phaseInFlight = false;
        if (autoRunning) {
            scheduleAutoContinue();
        } else {
            addNextButton(card, exec.nextActionLabel(), this::advanceToModelQuery);
            updateRunToEndAvailability();
        }
    }

    private Div buildLaneResolved(WalkthroughPhase.ToolOutcome oc) {
        Div lane = new Div();
        lane.addClassName("recipe-walkthrough__lane");
        lane.addClassName(oc.error()
                ? "recipe-walkthrough__lane--error"
                : "recipe-walkthrough__lane--ok");
        Span name = new Span(oc.name() + "(...)");
        name.addClassName("recipe-walkthrough__tool-name");
        Pre args = new Pre(prettyJson(oc.argumentsJson()));
        args.addClassName("recipe-walkthrough__json");
        Pre resultBlock = new Pre(prettyJson(oc.resultText()));
        resultBlock.addClassName("recipe-walkthrough__json");
        resultBlock.addClassName(oc.error()
                ? "recipe-walkthrough__json--error"
                : "recipe-walkthrough__json--result");
        lane.add(name, args, resultBlock);
        return lane;
    }

    private void advanceToFinalAnswer() {
        removePendingNextButton();
        if (latestModelQuery == null) return;
        WalkthroughPhase.FinalAnswer phase = engine.finalise(state, latestModelQuery);
        renderFinalAnswerCard(phase);
        runActive = false;
        autoRunning = false;
        runToEndButton.setEnabled(false);
    }

    private void afterSyncPhaseComplete() {
        if (autoRunning) {
            scheduleAutoContinue();
        } else {
            updateRunToEndAvailability();
        }
    }

    // ---------------------------------------------------------------- run-to-end

    private void runToEnd() {
        if (autoRunning || !runActive || phaseInFlight) return;
        autoRunning = true;
        runToEndButton.setEnabled(false);
        removePendingNextButton();
        continueAuto();
    }

    /**
     * Dispatches the next phase based on the current state. Synchronous
     * phases call {@link #afterSyncPhaseComplete()} which schedules the next
     * tick; asynchronous phases ({@link #advanceToModelQuery},
     * {@link #advanceToToolExecution}) call {@link #scheduleAutoContinue()}
     * from their completion callbacks.
     */
    private void continueAuto() {
        if (!autoRunning || state == null) return;
        WalkthroughPhase phase = state.currentPhase();
        if (phase instanceof WalkthroughPhase.Initial) {
            advanceToCatalog();
        } else if (phase instanceof WalkthroughPhase.ToolCatalog) {
            advanceToModelQuery();
        } else if (phase instanceof WalkthroughPhase.ModelQuery mq) {
            if (mq.toolCalls().isEmpty()) {
                advanceToFinalAnswer();
            } else {
                advanceToToolExecution();
            }
        } else if (phase instanceof WalkthroughPhase.ToolExecution) {
            advanceToModelQuery();
        } else if (phase instanceof WalkthroughPhase.FinalAnswer) {
            autoRunning = false;
        }
    }

    /**
     * Schedules a short-delayed transition into the summary card after a final
     * ModelQuery has rendered its Markdown. Mirrors {@link #scheduleAutoContinue}
     * but always fires regardless of {@code autoRunning} - the final summary
     * is shown even in pure step-by-step mode.
     */
    private void scheduleAutoSummaryAdvance() {
        UI ui = UI.getCurrent();
        Thread.startVirtualThread(() -> {
            try {
                Thread.sleep(AUTO_RUN_PAUSE_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                ui.access(this::advanceToFinalAnswer);
            } catch (UIDetachedException ignored) {
            }
        });
    }

    private void scheduleAutoContinue() {
        UI ui = UI.getCurrent();
        Thread.startVirtualThread(() -> {
            try {
                Thread.sleep(AUTO_RUN_PAUSE_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            }
            try {
                ui.access(this::continueAuto);
            } catch (UIDetachedException ignored) {
            }
        });
    }

    // ---------------------------------------------------------------- cards

    private void renderInitialCard(WalkthroughPhase.Initial phase, Runnable onNext) {
        Div card = newCard(null, "recipe-card--initial");
        Span chip = makeChip("recipe-chip--initial", VaadinIcon.FLAG_O, phase.title());
        Div header = headerRow(chip);
        Span subtitle = makeSubtitle(
                "Conversation context, ready to be sent. Nothing has hit the model yet.");
        Div result = new Div();
        result.addClassName("recipe-card__result");
        result.add(makeSection("System prompt", phase.systemPrompt()));
        result.add(makeSection("User message", phase.userMessage()));
        Div description = makeDescriptionBlock(phase.description());
        card.add(header, subtitle, result, description);
        trackContainer.add(card);
        addNextButton(card, phase.nextActionLabel(), onNext);
    }

    private void renderToolCatalogCard(WalkthroughPhase.ToolCatalog phase, Runnable onNext) {
        Div card = newCard(null, "recipe-card--catalog");
        Span chip = makeChip("recipe-chip--catalog", VaadinIcon.LIST, phase.title());
        Div header = headerRow(chip);
        Span subtitle = makeSubtitle(
                "MCP handshake + tools/list complete; the model can now ask for these tools. "
                        + "Click a badge to jump to its full JSON descriptor.");

        Div tags = new Div();
        tags.addClassName("recipe-walkthrough__tool-tags");

        Div entries = new Div();
        entries.addClassName("recipe-walkthrough__tool-entries");

        java.util.Map<String, Div> entryByName = new java.util.LinkedHashMap<>();
        for (JsonNode tool : phase.toolsArray()) {
            String toolName = tool.path("function").path("name").asText();
            if (toolName == null || toolName.isBlank()) continue;
            Div entry = new Div();
            entry.addClassName("recipe-walkthrough__tool-entry");
            entry.getElement().setAttribute("data-tool-name", toolName);

            Span entryTitle = new Span(new Icon(VaadinIcon.CODE), new Span(toolName));
            entryTitle.addClassName("recipe-walkthrough__tool-entry-title");

            String description = tool.path("function").path("description").asText("");
            if (!description.isBlank()) {
                Span entryDesc = new Span(description);
                entryDesc.addClassName("recipe-walkthrough__tool-entry-desc");
                entry.add(entryTitle, entryDesc);
            } else {
                entry.add(entryTitle);
            }
            Pre json = new Pre(prettyJson(tool.toString()));
            json.addClassName("recipe-walkthrough__json");
            entry.add(json);
            entries.add(entry);
            entryByName.put(toolName, entry);
        }

        for (String name : phase.toolNames()) {
            Span tag = new Span(name);
            tag.addClassName("recipe-walkthrough__tool-tag");
            Div target = entryByName.get(name);
            if (target != null) {
                tag.addClassName("recipe-walkthrough__tool-tag--clickable");
                tag.getElement().setAttribute("title",
                        "Jump to " + name + " descriptor");
                tag.getElement().setAttribute("role", "button");
                tag.getElement().setAttribute("tabindex", "0");
                tag.getElement().addEventListener("click",
                        ev -> scrollToToolEntry(target));
                tag.getElement().addEventListener("keydown",
                        ev -> scrollToToolEntry(target))
                        .setFilter("event.key === 'Enter' || event.key === ' '");
            }
            tags.add(tag);
        }

        Div result = new Div(tags, entries);
        result.addClassName("recipe-card__result");
        Div description = makeDescriptionBlock(phase.description());
        card.add(header, subtitle, result, description);
        trackContainer.add(card);
        addNextButton(card, phase.nextActionLabel(), onNext);
    }

    private void scrollToToolEntry(Div target) {
        target.getElement().executeJs(
                "this.scrollIntoView({behavior:'smooth', block:'start'});"
                        + "this.classList.add('recipe-walkthrough__tool-entry--flash');"
                        + "setTimeout(() => "
                        + "this.classList.remove('recipe-walkthrough__tool-entry--flash'),"
                        + " 1500);");
    }

    /**
     * Renders the terminal summary card: top stat tiles + per-phase bar chart.
     * The final Markdown answer itself was already rendered inside the last
     * ModelQuery card, so it is not repeated here.
     */
    private void renderFinalAnswerCard(WalkthroughPhase.FinalAnswer phase) {
        Div card = newCard(null, "recipe-card--final");
        Span chip = makeChip("recipe-chip--final", VaadinIcon.CHART_LINE,
                "5. Run summary");
        Div header = headerRow(chip);
        Span subtitle = makeSubtitle(
                "Timing and approximate token usage per phase. Token counts are "
                        + "estimated as streamed-chars / 4.");

        Div result = new Div();
        result.addClassName("recipe-card__result");
        result.add(buildSummaryTiles(phase));
        result.add(buildPhaseChart());

        Div description = makeDescriptionBlock(phase.description());
        card.add(header, subtitle, result, description);
        trackContainer.add(card);
    }

    private Div buildSummaryTiles(WalkthroughPhase.FinalAnswer phase) {
        long totalChars = 0;
        long totalDurationMs = 0;
        int toolCalls = 0;
        for (PhaseStat s : phaseStats) {
            totalDurationMs += s.duration().toMillis();
            if ("chars".equals(s.sizeLabel())) totalChars += s.sizeValue();
            if ("tool".equals(s.sizeLabel()) || "tools".equals(s.sizeLabel())) {
                toolCalls += (int) s.sizeValue();
            }
        }
        long wallClockMs = runStartedAt == null ? totalDurationMs
                : java.time.Duration.between(runStartedAt, java.time.Instant.now()).toMillis();
        long approxTokens = totalChars / 4;

        Div tiles = new Div();
        tiles.addClassName("recipe-walkthrough__summary-tiles");
        tiles.add(buildTile(VaadinIcon.CLOCK,
                formatMillis(wallClockMs), "Total time"));
        tiles.add(buildTile(VaadinIcon.REFRESH,
                Integer.toString(phase.iterations()), "Model iterations"));
        tiles.add(buildTile(VaadinIcon.COGS,
                Integer.toString(toolCalls), "Tool calls"));
        tiles.add(buildTile(VaadinIcon.FILE_TEXT_O,
                "≈ " + approxTokens, "Output tokens (~chars/4)"));
        return tiles;
    }

    private Div buildTile(VaadinIcon icon, String value, String label) {
        Div tile = new Div();
        tile.addClassName("recipe-walkthrough__tile");
        Icon i = new Icon(icon);
        i.addClassName("recipe-walkthrough__tile-icon");
        Span valueSpan = new Span(value);
        valueSpan.addClassName("recipe-walkthrough__tile-value");
        Span labelSpan = new Span(label);
        labelSpan.addClassName("recipe-walkthrough__tile-label");
        tile.add(i, valueSpan, labelSpan);
        return tile;
    }

    private Div buildPhaseChart() {
        Div chart = new Div();
        chart.addClassName("recipe-walkthrough__chart");

        Span chartTitle = makeSectionLabel(VaadinIcon.BAR_CHART_H,
                "Per-phase duration");
        chart.add(chartTitle);

        long maxMs = 1;
        for (PhaseStat s : phaseStats) {
            maxMs = Math.max(maxMs, s.duration().toMillis());
        }
        for (PhaseStat s : phaseStats) {
            chart.add(buildChartRow(s, maxMs));
        }
        return chart;
    }

    private Div buildChartRow(PhaseStat s, long maxMs) {
        Div row = new Div();
        row.addClassName("recipe-walkthrough__chart-row");

        Span label = new Span(s.label());
        label.addClassName("recipe-walkthrough__chart-label");

        long ms = s.duration().toMillis();
        double pct = Math.max(2.0, (ms * 100.0) / maxMs);
        Div barTrack = new Div();
        barTrack.addClassName("recipe-walkthrough__chart-track");
        Div bar = new Div();
        bar.addClassName("recipe-walkthrough__chart-bar");
        bar.addClassName("recipe-walkthrough__chart-bar--" + s.colorClass());
        bar.getStyle().set("width", String.format(java.util.Locale.ROOT,
                "%.1f%%", pct));
        barTrack.add(bar);

        Span duration = new Span(formatMillis(ms));
        duration.addClassName("recipe-walkthrough__chart-duration");

        Span size = new Span(s.sizeValue() + " " + s.sizeLabel());
        size.addClassName("recipe-walkthrough__chart-size");

        row.add(label, barTrack, duration, size);
        return row;
    }

    private static String formatMillis(long ms) {
        if (ms < 1000) return ms + " ms";
        return String.format(java.util.Locale.ROOT, "%.2f s", ms / 1000.0);
    }

    private void markCardError(Div card, Div description, Div progressWrap,
                               String message) {
        card.removeClassName("running");
        card.addClassName("error");
        description.removeAll();
        description.add(makeDescriptionLabel("Error"));
        description.add(new Div(new Span(message)));
        if (progressWrap != null) {
            progressWrap.getElement().removeFromParent();
        }
        runActive = false;
        autoRunning = false;
        phaseInFlight = false;
        runToEndButton.setEnabled(false);
    }

    // ---------------------------------------------------------------- builders

    private Div newCard(String runningState, String variantClass) {
        Div card = new Div();
        card.addClassName("recipe-card");
        card.addClassName("recipe-walkthrough__step");
        card.addClassName(variantClass);
        if ("running".equals(runningState)) card.addClassName("running");
        return card;
    }

    private Span makeChip(String variant, VaadinIcon icon, String label) {
        Span chip = new Span(new Icon(icon), new Span(label));
        chip.addClassName("recipe-chip");
        chip.addClassName(variant);
        return chip;
    }

    private Div headerRow(Span chip) {
        Div header = new Div(chip);
        header.addClassName("recipe-answer__header");
        return header;
    }

    private Span makeSubtitle(String text) {
        Span subtitle = new Span(text);
        subtitle.addClassName("recipe-card__subtitle");
        return subtitle;
    }

    private Div makeDescription() {
        Div description = new Div();
        description.addClassName("recipe-walkthrough__description");
        return description;
    }

    private Div makeDescriptionBlock(String text) {
        Div description = new Div();
        description.addClassName("recipe-walkthrough__description");
        description.add(makeDescriptionLabel("Description"));
        description.add(new Div(new Span(text)));
        return description;
    }

    private Span makeDescriptionLabel(String text) {
        Span label = new Span(new Icon(VaadinIcon.INFO_CIRCLE_O), new Span(text));
        label.addClassName("recipe-walkthrough__description-label");
        return label;
    }

    private Div makeSection(String label, String content) {
        Div section = new Div();
        section.addClassName("recipe-walkthrough__section");
        Span title = new Span(label);
        title.addClassName("recipe-walkthrough__section-title");
        Pre body = new Pre(content == null ? "" : content);
        body.addClassName("recipe-walkthrough__text-block");
        section.add(title, body);
        return section;
    }

    private Span makeSectionLabel(VaadinIcon icon, String label) {
        Span span = new Span(new Icon(icon), new Span(label));
        span.addClassName("recipe-walkthrough__section-label");
        return span;
    }

    /**
     * Renders the exact message array (and tools array) about to be sent to
     * the model. One row per message; assistant rows additionally show their
     * pending tool_calls; tool-result rows show which call they came from.
     */
    private Div buildRequestPayloadSection(java.util.List<ObjectNode> messages,
                                           ArrayNode toolsArray) {
        Div section = new Div();
        section.addClassName("recipe-walkthrough__request");

        int toolCount = toolsArray == null ? 0 : toolsArray.size();
        Span title = makeSectionLabel(VaadinIcon.SIGN_IN,
                "Request payload sent to Ollama (" + messages.size()
                        + " " + (messages.size() == 1 ? "message" : "messages")
                        + ", " + toolCount + " tool descriptors)");
        section.add(title);

        for (int i = 0; i < messages.size(); i++) {
            section.add(buildRequestMessageRow(i, messages.get(i)));
        }
        return section;
    }

    private Div buildRequestMessageRow(int idx, ObjectNode msg) {
        Div row = new Div();
        row.addClassName("recipe-walkthrough__msg");
        String role = msg.path("role").asText("unknown");
        row.addClassName("recipe-walkthrough__msg--" + role);

        Span head = new Span(new Span("#" + idx), new Span(role));
        head.addClassName("recipe-walkthrough__msg-head");
        if ("tool".equals(role)) {
            String fromTool = msg.path("name").asText(null);
            if (fromTool != null && !fromTool.isBlank()) {
                Span meta = new Span("from " + fromTool);
                meta.addClassName("recipe-walkthrough__msg-meta");
                head.add(meta);
            }
        }
        row.add(head);

        String content = msg.path("content").asText("");
        if (!content.isBlank()) {
            Pre body = new Pre(content);
            body.addClassName("recipe-walkthrough__msg-content");
            row.add(body);
        }

        JsonNode toolCalls = msg.path("tool_calls");
        if (toolCalls.isArray() && toolCalls.size() > 0) {
            for (JsonNode tc : toolCalls) {
                Div call = new Div();
                call.addClassName("recipe-walkthrough__msg-toolcall");
                Span name = new Span("-> " + tc.path("function").path("name").asText()
                        + "(...)");
                name.addClassName("recipe-walkthrough__tool-name");
                Pre args = new Pre(prettyJson(
                        tc.path("function").path("arguments").asText("")));
                args.addClassName("recipe-walkthrough__json");
                call.add(name, args);
                row.add(call);
            }
        }
        return row;
    }

    private Span makeParallelMarker(int count) {
        Span marker = new Span(new Icon(VaadinIcon.CONNECT), new Span(
                "Parallel - " + count + " concurrent virtual threads"));
        marker.addClassName("recipe-walkthrough__parallel-marker");
        return marker;
    }

    private void addNextButton(Div card, String label, Runnable action) {
        if (autoRunning) return;
        Button next = new Button(label, new Icon(VaadinIcon.ARROW_RIGHT));
        next.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        next.addClickListener(ev -> action.run());
        Div bar = new Div(next);
        bar.addClassName("recipe-walkthrough__step-action");
        card.add(bar);
    }

    /**
     * Removes the action bar from the most recent card before adding the new
     * phase, so the resolved card no longer offers its now-stale next-step
     * control.
     */
    private void removePendingNextButton() {
        int count = trackContainer.getComponentCount();
        if (count == 0) return;
        Component last = trackContainer.getComponentAt(count - 1);
        if (last instanceof Div lastCard) {
            lastCard.getChildren()
                    .filter(c -> c instanceof Div d
                            && d.getClassNames().contains("recipe-walkthrough__step-action"))
                    .findFirst()
                    .ifPresent(lastCard::remove);
        }
    }

    private static String prettyJson(String raw) {
        if (raw == null) return "";
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return "";
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) {
            return raw;
        }
        try {
            JsonNode tree = PRETTY.readTree(trimmed);
            return PRETTY.writeValueAsString(tree);
        } catch (Exception e) {
            return raw;
        }
    }
}
