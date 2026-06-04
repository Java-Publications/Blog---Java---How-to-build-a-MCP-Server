package com.svenruppert.mcp.ui;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.markdown.Markdown;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

@Route(value = "", layout = MainLayout.class)
@PageTitle("Comparison")
public final class MainView extends Div implements HasLogger {

    private final SessionServices services = SessionServices.get();
    private final Sidebar sidebar = new Sidebar(services.pantry(), services.profile());

    private final TextArea questionInput = new TextArea();
    private final Checkbox mcpToggle = new Checkbox("Enable MCP");
    private final Button sendButton = new Button("Ask");

    private static final String PLACEHOLDER_PLAIN =
            "_Generic answers will appear here..._";
    private static final String PLACEHOLDER_MCP =
            "_Answers using your pantry will appear here..._";

    private final Markdown leftBody = new Markdown(PLACEHOLDER_PLAIN);
    private final Markdown rightBody = new Markdown(PLACEHOLDER_MCP);
    private final StringBuilder leftBuffer = new StringBuilder();
    private final StringBuilder rightBuffer = new StringBuilder();
    private final ChatProgressView leftProgress = new ChatProgressView();
    private final ChatProgressView rightProgress = new ChatProgressView();

    public MainView() {
        addClassName("recipe-shell");
        setSizeFull();

        Div body = new Div(buildMain(), sidebar);
        body.addClassName("recipe-body");
        body.setSizeFull();

        add(body);
    }

    // ---------------------------------------------------------------- main

    private Div buildMain() {
        Div main = new Div(buildQuestionCard(), buildAnswers());
        main.addClassName("recipe-main");
        return main;
    }

    private Div buildQuestionCard() {
        Div card = new Div();
        card.addClassNames("recipe-card", "recipe-card--question");

        Span title = new Span(new Icon(VaadinIcon.QUESTION_CIRCLE_O),
                new Span("Ask a question"));
        title.addClassName("recipe-card__title");

        Span subtitle = new Span(
                "Both columns are processed in parallel. The right column uses MCP "
                        + "to read your pantry and dietary profile.");
        subtitle.addClassName("recipe-card__subtitle");

        questionInput.setPlaceholder("e.g. What can I cook tonight that's quick and vegetarian?");
        questionInput.setWidthFull();
        questionInput.setMinHeight("84px");
        questionInput.setMaxHeight("180px");
        questionInput.setClearButtonVisible(true);

        mcpToggle.setValue(true);
        mcpToggle.getElement().setProperty("title",
                "When enabled, the right panel grants the model access to the pantry, " +
                "expiring items and the dietary profile via the MCP server.");

        sendButton.setIcon(new Icon(VaadinIcon.PAPERPLANE));
        sendButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY, ButtonVariant.LUMO_LARGE);
        sendButton.addClickListener(ev -> handleSend());
        sendButton.addClickShortcut(Key.ENTER);

        Div bar = new Div(questionInput, mcpToggle, sendButton);
        bar.addClassName("recipe-question-bar");

        card.add(title, subtitle, bar);
        return card;
    }

    private Div buildAnswers() {
        Div answers = new Div(buildAnswerColumn(false), buildAnswerColumn(true));
        answers.addClassName("recipe-answers");
        return answers;
    }

    private Div buildAnswerColumn(boolean mcp) {
        Div col = new Div();
        col.addClassNames("recipe-answer", mcp ? "recipe-answer--mcp" : "recipe-answer--plain");

        Span chip = new Span();
        chip.addClassNames("recipe-chip", mcp ? "recipe-chip--mcp" : "recipe-chip--plain");
        if (mcp) {
            chip.add(new Icon(VaadinIcon.MAGIC), new Span("With MCP"));
        } else {
            chip.add(new Icon(VaadinIcon.COMMENT_O), new Span("Without MCP"));
        }

        Div header = new Div(chip);
        header.addClassName("recipe-answer__header");

        Span subtitle = new Span(mcp
                ? "Has access to your pantry & profile"
                : "Generic recipe knowledge only");
        subtitle.addClassName("recipe-card__subtitle");

        ChatProgressView progress = mcp ? rightProgress : leftProgress;
        Markdown body = mcp ? rightBody : leftBody;
        body.addClassName("recipe-answer__body");

        col.add(header, subtitle, progress, body);
        return col;
    }

    // ---------------------------------------------------------------- chat

    private void handleSend() {
        String question = questionInput.getValue();
        if (question == null || question.isBlank()) return;

        leftBuffer.setLength(0);
        rightBuffer.setLength(0);
        leftBody.setContent("");
        rightBody.setContent("");
        leftProgress.clear();
        rightProgress.clear();
        sendButton.setEnabled(false);

        UI ui = UI.getCurrent();
        boolean withMcp = mcpToggle.getValue();
        AtomicReference<Boolean> leftDone  = new AtomicReference<>(Boolean.FALSE);
        AtomicReference<Boolean> rightDone = new AtomicReference<>(!withMcp);

        Thread.startVirtualThread(() -> runPlain(ui, question, leftDone, rightDone));
        if (withMcp) {
            Thread.startVirtualThread(() -> runWithMcp(ui, question, leftDone, rightDone));
        } else {
            ui.access(() -> rightBody.setContent("_(MCP disabled - check the box to enable.)_"));
        }
    }

    private void runPlain(UI ui, String question,
                          AtomicReference<Boolean> leftDone, AtomicReference<Boolean> rightDone) {
        try {
            services.ollama().chatPlain(Prompts.SYSTEM_PLAIN, question,
                    chunk -> ui.access(() -> {
                        leftBuffer.append(chunk);
                        leftBody.setContent(leftBuffer.toString());
                    }),
                    ev -> ui.access(() -> leftProgress.append(ev)));
        } catch (Exception e) {
            logger().warn("Plain chat failed", e);
            ui.access(() -> leftBody.setContent("**Error:** " + e.getMessage()));
        } finally {
            leftDone.set(Boolean.TRUE);
            maybeReenable(ui, leftDone, rightDone);
        }
    }

    /**
     * Drives the shared {@link WalkthroughEngine} as an automatic loop: same
     * phase implementations as the step-by-step walkthrough view, no pauses
     * between phases.
     */
    private void runWithMcp(UI ui, String question,
                            AtomicReference<Boolean> leftDone, AtomicReference<Boolean> rightDone) {
        WalkthroughEngine engine = services.engine();
        Instant start = Instant.now();
        try {
            WalkthroughState state = engine.startRun(Prompts.SYSTEM_MCP, question);
            ui.access(() -> rightProgress.append(
                    ChatProgress.info("Fetching tool list from MCP server")));
            WalkthroughPhase.ToolCatalog catalog = engine.fetchToolCatalogue(state);
            ui.access(() -> rightProgress.append(
                    ChatProgress.info("Loaded " + catalog.toolNames().size()
                            + " tools from MCP server",
                            String.join(", ", catalog.toolNames()))));

            for (int safety = 0; safety < WalkthroughEngine.MAX_ITERATIONS; safety++) {
                final int iterNumber = state.iteration() + 1;
                ui.access(() -> rightProgress.append(ChatProgress.stream(
                        "Iteration " + iterNumber + ": streaming reply...")));
                WalkthroughPhase.ModelQuery query = engine.runModelQuery(state,
                        chunk -> ui.access(() -> {
                            rightBuffer.append(chunk);
                            rightBody.setContent(rightBuffer.toString());
                        }));
                if (query.toolCalls().isEmpty()) {
                    Duration elapsed = Duration.between(start, Instant.now());
                    int it = state.iteration();
                    ui.access(() -> rightProgress.append(ChatProgress.success(
                            "Reply complete after " + it + " iteration"
                                    + (it == 1 ? "" : "s"),
                            elapsed)));
                    return;
                }
                for (WalkthroughPhase.PendingToolCall pc : query.toolCalls()) {
                    ui.access(() -> rightProgress.append(ChatProgress.toolCall(
                            "Call " + pc.name() + "(...)", pc.argumentsJson())));
                }
                WalkthroughPhase.ToolExecution exec = engine.executeTools(state, query);
                for (WalkthroughPhase.ToolOutcome oc : exec.outcomes()) {
                    ChatProgress event = oc.error()
                            ? ChatProgress.error(oc.name() + ": " + oc.resultText())
                            : ChatProgress.toolResult("Result from " + oc.name(),
                                    oc.resultText());
                    ui.access(() -> rightProgress.append(event));
                }
            }
            ui.access(() -> rightProgress.append(ChatProgress.info(
                    "Reached max tool-call iteration limit. Stopping.")));
            ui.access(() -> rightBuffer.append(
                    "\n\n[Reached the maximum tool-call iteration limit. Stopping here.]"));
            ui.access(() -> rightBody.setContent(rightBuffer.toString()));
        } catch (Exception e) {
            logger().warn("MCP chat failed", e);
            ui.access(() -> rightProgress.append(ChatProgress.error(e.getMessage())));
            ui.access(() -> rightBody.setContent("**Error:** " + e.getMessage()));
        } finally {
            rightDone.set(Boolean.TRUE);
            maybeReenable(ui, leftDone, rightDone);
            ui.access(sidebar::refreshGrid);
            ui.access(sidebar::refreshProfileForm);
        }
    }

    private void maybeReenable(UI ui,
                               AtomicReference<Boolean> leftDone,
                               AtomicReference<Boolean> rightDone) {
        if (leftDone.get() && rightDone.get()) {
            ui.access(() -> sendButton.setEnabled(true));
        }
    }
}
