package com.svenruppert.mcp.ui;

import com.vaadin.flow.component.page.AppShellConfigurator;
import com.vaadin.flow.component.page.Push;
import com.vaadin.flow.theme.Theme;
import com.vaadin.flow.theme.lumo.Lumo;

@Push
@Theme(value = "recipe", variant = Lumo.LIGHT)
public class AppShell implements AppShellConfigurator {
}
