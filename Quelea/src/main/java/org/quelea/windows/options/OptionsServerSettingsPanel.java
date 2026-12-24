/*
 * This file is part of Quelea, free projection software for churches.
 *
 * Copyright (C) 2012 Michael Berry
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.quelea.windows.options;

import com.dlsc.formsfx.model.structure.Field;
import com.dlsc.formsfx.model.structure.StringField;
import com.dlsc.formsfx.model.validators.IntegerRangeValidator;
import com.dlsc.formsfx.model.validators.StringLengthValidator;
import com.dlsc.formsfx.model.validators.ValidationResult;
import com.dlsc.preferencesfx.formsfx.view.controls.SimpleTextControl;
import com.dlsc.preferencesfx.model.Category;
import com.dlsc.preferencesfx.model.Group;
import com.dlsc.preferencesfx.model.Setting;

import java.util.HashMap;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;

import org.quelea.services.languages.LabelGrabber;
import org.quelea.services.utils.QueleaProperties;
import org.quelea.windows.options.customprefs.MobileServerPreference;
import org.quelea.windows.options.customprefs.PasswordPreference;
import org.quelea.windows.options.customprefs.RemoteDevicesPreference;

import static org.quelea.services.utils.QueleaPropertyKeys.*;
import org.quelea.windows.style.QueleaIcon;

/**
 * The panel that shows the mobile lyrics and remote control options.
 * <p>
 *
 * @author Arvid
 */
public class OptionsServerSettingsPanel {
    private HashMap<Field<?>, ObservableValue<? extends Boolean>> bindings;
    private MobileServerPreference lyricsPreference;
    private MobileServerPreference remotePreference;
    private BooleanProperty useMobileLyricsProperty;
    private StringProperty lyricsPortNumberProperty;
    private StringField mobileLyricsField;
    private BooleanProperty useMobileRemoteProperty;
    private StringProperty remotePortNumberProperty;
    private StringField remoteField;
    private StringProperty passwordProperty;
    private BooleanProperty useNdiProperty;
    private StringProperty ndiNameProperty;
    private StringField ndiNameField;
    private DoubleProperty ndiFrameRateProperty;
    private BooleanProperty useRemoteV2Property;
    private StringProperty remoteV2PortProperty;
    private StringField remoteV2PortField;
    private StringField remoteV2DevicesField;

    /**
     * Create the server settings panel.
     *
     * @param bindings HashMap of bindings to setup after the dialog has been created
     */
    OptionsServerSettingsPanel(HashMap<Field<?>, ObservableValue<? extends Boolean>> bindings) {
        this.bindings = bindings;
        lyricsPreference = new MobileServerPreference(true);
        remotePreference = new MobileServerPreference(false);

        useMobileLyricsProperty = new SimpleBooleanProperty(QueleaProperties.get().getUseMobLyrics());
        lyricsPortNumberProperty = new SimpleStringProperty(String.valueOf(QueleaProperties.get().getMobLyricsPort()));
        mobileLyricsField = Field.ofStringType(lyricsPortNumberProperty).render(lyricsPreference);
        mobileLyricsField.validate(this::validatePortNumber);
        bindings.put(mobileLyricsField, useMobileLyricsProperty.not());

        useMobileRemoteProperty = new SimpleBooleanProperty(QueleaProperties.get().getUseRemoteControl());
        remotePortNumberProperty = new SimpleStringProperty(String.valueOf(QueleaProperties.get().getRemoteControlPort()));
        remoteField = Field.ofStringType(remotePortNumberProperty).render(remotePreference);
        remoteField.validate(this::validatePortNumber);
        bindings.put(remoteField, useMobileRemoteProperty.not());

        passwordProperty = new SimpleStringProperty(QueleaProperties.get().getRemoteControlPassword());

        useNdiProperty = new SimpleBooleanProperty(QueleaProperties.get().getNdiOutputEnabled());
        ndiNameProperty = new SimpleStringProperty(QueleaProperties.get().getNdiSourceName());
        ndiNameField = Field.ofStringType(ndiNameProperty).render(new SimpleTextControl());
        ndiNameField.validate(StringLengthValidator.atLeast(1, LabelGrabber.INSTANCE.getLabel("ndi.source.name.required")));
        bindings.put(ndiNameField, useNdiProperty.not());
        ndiFrameRateProperty = new SimpleDoubleProperty(QueleaProperties.get().getNdiFrameRate());
        useRemoteV2Property = new SimpleBooleanProperty(QueleaProperties.get().getUseRemoteV2());
        remoteV2PortProperty = new SimpleStringProperty(String.valueOf(QueleaProperties.get().getRemoteV2Port()));
        // PreferencesFX needs its own controls; formsfx's default one breaks the dialog.
        remoteV2PortField = Field.ofStringType(remoteV2PortProperty)
                .render(new com.dlsc.preferencesfx.formsfx.view.controls.SimpleTextControl());
        remoteV2PortField.validate(this::validatePortNumber);
        bindings.put(remoteV2PortField, useRemoteV2Property.not());
        remoteV2DevicesField = Field.ofStringType("").render(new RemoteDevicesPreference());
    }

    private ValidationResult validatePortNumber(String s) {
        int portNum = 0;
        try {
            portNum = Integer.parseInt(s);
        } catch (NumberFormatException ignored) {}
        return IntegerRangeValidator.between(1029, 49151, LabelGrabber.INSTANCE.getLabel("enter.valid.port")).validate(portNum);
    }

    public Category getServerTab() {
        return Category.of(LabelGrabber.INSTANCE.getLabel("server.settings.heading"),
                QueleaIcon.SERVER.create(),
                Group.of(LabelGrabber.INSTANCE.getLabel("mobile.lyrics.heading"),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("use.mobile.lyrics.label"), useMobileLyricsProperty)
                                .customKey(useMobLyricsKey),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("port.number.label"), mobileLyricsField, lyricsPortNumberProperty)
                                .customKey(mobLyricsPortKey)
                ),
                Group.of(LabelGrabber.INSTANCE.getLabel("mobile.remote.heading"),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("use.remote.control.label"), useMobileRemoteProperty)
                                .customKey(useRemoteControlKey),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("port.number.label"), remoteField, remotePortNumberProperty)
                                .customKey(remoteControlPortKey),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("remote.control.password"),
                                Field.ofStringType(passwordProperty).render(new PasswordPreference()), passwordProperty)
                                .customKey(remoteControlPasswordKey)
                ),
                Group.of(LabelGrabber.INSTANCE.getLabel("ndi.output.heading"),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("use.ndi.output.label"), useNdiProperty)
                                .customKey(ndiOutputEnabledKey),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("ndi.source.name.label"), ndiNameField, ndiNameProperty)
                                .customKey(ndiSourceNameKey),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("ndi.frame.rate.label"), ndiFrameRateProperty, 5, 60, 5)
                                .customKey(ndiFrameRateKey)
                ),
                Group.of(LabelGrabber.INSTANCE.getLabel("remote.v2.heading"),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("use.remote.v2.label"), useRemoteV2Property)
                                .customKey(useRemoteV2Key),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("port.number.label"), remoteV2PortField, remoteV2PortProperty)
                                .customKey(remoteV2PortKey),
                        Setting.of(LabelGrabber.INSTANCE.getLabel("remote.v2.devices.label"), remoteV2DevicesField,
                                new SimpleStringProperty(""))
                                .customKey(remoteV2DevicesUiKey)
                )
        );
    }

    public MobileServerPreference getLyricsPreference() {
        return lyricsPreference;
    }

    public MobileServerPreference getRemotePreference() {
        return remotePreference;
    }

}
