package com.winlator.cmod.contentdialog;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.winlator.cmod.R;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.widget.MultiSelectionComboBox;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

public class GraphicsDriverConfigDialog extends ContentDialog {

    private static final String TAG = "GraphicsDriverConfigDialog"; // Tag for logging
    private Spinner sVersion;
    private Spinner sVulkanVersion;
    private MultiSelectionComboBox mscAvailableExtensions;
    private Spinner sGPUName;
    private Spinner sMaxDeviceMemory;
    private Spinner sPresentMode;
    private Spinner sResourceType;
    private CheckBox cbSyncFrame;
    private CheckBox cbDisablePresentWait;

    private String selectedVulkanVersion;
    private String selectedVersion;
    private String blacklistedExtensions = "";
    private String selectedGPUName;
    private String selectedDeviceMemory;

    private Spinner sOpenglDriver;
    private String openglBackend;

    private String isSyncFrame;
    private String isDisablePresentWait;
    private String selectedPresentMode;
    private String selectedResourceType;
    private final HashMap<String, String> config;

    private void loadGPUNameSpinner(Context context, Spinner spinner)  {
        String gpuNameList = FileUtils.readString(context, "gpu_cards.json");
        ArrayList<String> entries = new ArrayList<>();

        entries.add("Device");

        try {
            JSONArray jarray = new JSONArray(gpuNameList);
            for (int i = 0; i < jarray.length(); i++) {
                JSONObject jobj = jarray.getJSONObject(i);
                String gpuName = jobj.getString("name");
                entries.add(gpuName);
            }
            ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, entries);
            spinner.setAdapter(adapter);
        }
        catch (JSONException e) {
        }
    }

    public static HashMap<String, String> parseGraphicsDriverConfig(String graphicsDriverConfig) {
        HashMap<String, String> mappedConfig = new HashMap<>();
        String[] configElements = graphicsDriverConfig.split(";");
        for (String element : configElements) {
            String key;
            String value;
            String[] splittedElement = element.split("=");
            key = splittedElement[0];
            if (splittedElement.length > 1)
                value = element.split("=")[1];
            else
                value = "";
            mappedConfig.put(key, value);
        }
        return mappedConfig;
    }

    public static String toGraphicsDriverConfig(HashMap<String, String> config) {
        if (config == null || config.isEmpty()) return "";
        String graphicsDriverConfig = "";
        for (Map.Entry<String, String> entry : config.entrySet()) {
            graphicsDriverConfig += entry.getKey() + "=" + (entry.getValue() != null ? entry.getValue() : "") + ";";
        }
        return graphicsDriverConfig.substring(0, graphicsDriverConfig.length() - 1);
    }

    public static String getVersion(String graphicsDriverConfig) {
        HashMap<String, String> config = parseGraphicsDriverConfig(graphicsDriverConfig);
        return config.get("version");
    }

    public static String getExtensionsBlacklist(String graphicsDriverConfig) {
        HashMap<String, String> config = parseGraphicsDriverConfig(graphicsDriverConfig);
        return config.get("blacklistedExtensions");
    }

    public String writeGraphicsDriverConfig() {
        // Hidden spinners (PanVK hides the version/vulkan rows) may never have delivered a value;
        // write empty strings instead of null so a later parse can never see a missing key.
        config.put("vulkanVersion", selectedVulkanVersion != null ? selectedVulkanVersion : "1.3");
        config.put("version", selectedVersion != null ? selectedVersion : "");
        config.put("blacklistedExtensions", blacklistedExtensions != null ? blacklistedExtensions : "");
        config.put("maxDeviceMemory", String.valueOf(StringUtils.parseNumber(selectedDeviceMemory != null ? selectedDeviceMemory : "0")));
        config.put("presentMode", selectedPresentMode != null ? selectedPresentMode : "mailbox");
        config.put("syncFrame", isSyncFrame != null ? isSyncFrame : "0");
        config.put("disablePresentWait", isDisablePresentWait != null ? isDisablePresentWait : "0");
        config.put("resourceType", selectedResourceType != null ? selectedResourceType : "auto");
        config.put("gpuName", selectedGPUName != null ? selectedGPUName : "Device");
        // OpenGL backend: one key carries the choice. The two legacy keys stay in sync so an
        // older build reads the same outcome.
        String backend = openglBackend != null ? openglBackend : com.winlator.cmod.container.Container.OPENGL_GLADIO;
        config.put("openglDriver", backend);
        config.put("useZink", com.winlator.cmod.container.Container.OPENGL_ZINK.equals(backend) ? "1" : "0");
        config.put("gladio", com.winlator.cmod.container.Container.OPENGL_ZINK.equals(backend) ? "0" : "1");

        String graphicsDriverConfig = toGraphicsDriverConfig(config);
        Log.i(TAG, "Written config " + graphicsDriverConfig);
        return graphicsDriverConfig;
    }

    private String[] queryAvailableExtensions(String driver, Context context) {
        return GPUInformation.enumerateExtensions(driver, context);
    }
  
    public GraphicsDriverConfigDialog(View anchor, String graphicsDriver, TextView graphicsDriverVersionView) {
        super(anchor.getContext(), R.layout.graphics_driver_config_dialog);
        this.config = new HashMap<>();
        initializeDialog(anchor, graphicsDriver, graphicsDriverVersionView);
    }

    private void initializeDialog(View anchor, String graphicsDriver, TextView graphicsDriverVersionView) {
        setIcon(R.drawable.icon_settings);
        setTitle(anchor.getContext().getString(R.string.graphics_driver_configuration));

        String graphicsDriverConfig = anchor.getTag().toString();

        sVersion = findViewById(R.id.SGraphicsDriverVersion);
        sVulkanVersion = findViewById(R.id.SGraphicsDriverVulkanVersion);
        mscAvailableExtensions = findViewById(R.id.MSCAvailableExtensions);
        sPresentMode = findViewById(R.id.SGraphicsDriverPresentMode);
        sGPUName = findViewById(R.id.SGraphicsDriverGPUName);
        sMaxDeviceMemory = findViewById(R.id.SGraphicsDriverMaxDeviceMemory);
        sResourceType = findViewById(R.id.SGraphicsDriverResourceType);
        cbSyncFrame = findViewById(R.id.CBSyncFrame);
        cbDisablePresentWait = findViewById(R.id.CBDisablePresentWait);

        HashMap<String, String> config = parseGraphicsDriverConfig(graphicsDriverConfig);
        this.config.putAll(config);

        String vulkanVersion = config.get("vulkanVersion");
        String initialVersion = config.get("version");
        String blExtensions = config.get("blacklistedExtensions");
        String gpuName = config.get("gpuName");
        String maxDeviceMemory = config.get("maxDeviceMemory");
        String syncFrame = config.get("syncFrame");
        String disablePresentWait = config.get("disablePresentWait");
        String presentMode = config.get("presentMode");
        String resourceType = config.get("resourceType");

        // Every value the confirm callback writes must be defined even when a hidden spinner or a
        // legacy config never produced an onItemSelected event (PanVK hides several of them).
        selectedVulkanVersion = vulkanVersion != null && !vulkanVersion.isEmpty() ? vulkanVersion : "1.3";
        selectedVersion = initialVersion != null ? initialVersion : "";
        selectedGPUName = gpuName != null ? gpuName : "Device";
        selectedDeviceMemory = maxDeviceMemory != null ? maxDeviceMemory : "0";
        selectedPresentMode = presentMode != null ? presentMode : "mailbox";
        selectedResourceType = resourceType != null ? resourceType : "auto";

        // Update the selectedVersion whenever the user selects a different version
        sVersion.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object item = sVersion.getSelectedItem();
                selectedVersion = item != null ? item.toString() : "";
                String[] availableExtensions = queryAvailableExtensions(selectedVersion, anchor.getContext());
                String blacklistedExtensions = "";

                mscAvailableExtensions.setItems(availableExtensions, "Extensions");
                mscAvailableExtensions.setSelectedItems(availableExtensions);

                if(selectedVersion.equals(initialVersion))
                    blacklistedExtensions = blExtensions;

                String[] bl = blacklistedExtensions.split("\\,");

                for (String extension : bl) {
                    mscAvailableExtensions.unsetSelectedItem(extension);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                Object item = sVersion.getSelectedItem();
                selectedVersion = item != null ? item.toString() : "";
                Log.d(TAG, "User selected version: " + selectedVersion);
            }
        });

        sVulkanVersion.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object item = sVulkanVersion.getSelectedItem();
                if (item != null) selectedVulkanVersion = item.toString();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {

            }
        });

        sGPUName.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object item = sGPUName.getSelectedItem();
                if (item != null) selectedGPUName = item.toString();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {

            }
        });

        sMaxDeviceMemory.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object item = sMaxDeviceMemory.getSelectedItem();
                if (item != null) selectedDeviceMemory = item.toString();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {

            }
        });

        sPresentMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Object item = sPresentMode.getSelectedItem();
                if (item != null) selectedPresentMode = item.toString();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {

            }
        });

        sResourceType.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                Object item = sResourceType.getSelectedItem();
                if (item != null) selectedResourceType = item.toString();
            }

            @Override
            public void onNothingSelected(AdapterView<?> adapterView) {

            }
        });

        isSyncFrame = syncFrame != null ? syncFrame : "0";
        cbSyncFrame.setChecked(isSyncFrame.equals("1") ? true : false);
        cbSyncFrame.setOnCheckedChangeListener((buttonView, isChecked) -> {
            isSyncFrame = isChecked ? "1" : "0";
        });

        isDisablePresentWait = disablePresentWait != null ? disablePresentWait : "0";
        cbDisablePresentWait.setChecked(isDisablePresentWait.equals("1") ? true : false);
        cbDisablePresentWait.setOnCheckedChangeListener((buttonView, isChecked) -> {
            isDisablePresentWait = isChecked ? "1" : "0";
        });

        // OpenGL driver: the two exclusive buttons (Zink / Gladio) are one list; the choice only
        // records which GL stack the X11 GLX server and the guest environment should use.
        sOpenglDriver = findViewById(R.id.SOpenglDriver);
        openglBackend = com.winlator.cmod.container.Container
                .getOpenglBackend(graphicsDriver, graphicsDriverConfig);
        sOpenglDriver.setSelection(backendToIndex(openglBackend), false);
        sOpenglDriver.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                openglBackend = indexToBackend(position);
                Log.i(TAG, "OpenGL driver selected: " + openglBackend);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        // Ensure ContentsManager syncContents is called
        ContentsManager contentsManager = new ContentsManager(anchor.getContext());
        contentsManager.syncContents();
        
        // Populate the spinner with available versions from ContentsManager and pre-select the initial version
        populateGraphicsDriverVersions(anchor.getContext(), contentsManager, vulkanVersion, initialVersion, blExtensions, gpuName, maxDeviceMemory, presentMode, resourceType, graphicsDriver);

        // Standalone PanVK ignores the wrapper/adrenotools settings; hide them with their labels.
        // Their values are still written back unchanged, so switching back to a wrapper keeps them.
        if (com.winlator.cmod.container.Container.isPanVK(graphicsDriver)) {
            for (View v : new View[]{sVulkanVersion, sVersion, mscAvailableExtensions, sGPUName, sMaxDeviceMemory, sResourceType}) {
                android.view.ViewGroup parent = (android.view.ViewGroup) v.getParent();
                int index = parent.indexOfChild(v);
                if (index > 0) parent.getChildAt(index - 1).setVisibility(View.GONE);
                v.setVisibility(View.GONE);
            }
            cbDisablePresentWait.setVisibility(View.GONE);
        }
        // The legacy Zink toggle is gone for good: its row in the layout stays only so that a
        // downgrade to an older APK still finds the id, and it is never shown.
        View legacyZink = findViewById(R.id.BTUseZinkDriver);
        if (legacyZink != null) legacyZink.setVisibility(View.GONE);
        View legacyGladio = findViewById(R.id.BTGladioDriver);
        if (legacyGladio != null) legacyGladio.setVisibility(View.GONE);

        setOnConfirmCallback(() -> {
            try {
                blacklistedExtensions = mscAvailableExtensions.getUnSelectedItemsAsString();

                if (graphicsDriverVersionView != null)
                    graphicsDriverVersionView.setText(selectedVersion);

                anchor.setTag(writeGraphicsDriverConfig());
            } catch (Exception e) {
                // A legacy/shortcut config can miss keys the hidden PanVK rows would normally
                // provide; never let the confirm crash the app over a config write.
                Log.e(TAG, "Failed to write graphics driver config", e);
            }
        });
    }

    private void populateGraphicsDriverVersions(Context context, ContentsManager contentsManager, String vulkanVersion, @Nullable String initialVersion, @Nullable String blExtensions, String gpuName, String maxDeviceMemory, String presentMode, String selectedResourceType, String graphicsDriver) {
        List<String> wrapperVersions = new ArrayList<>();
        String[] wrapperDefaultVersions = context.getResources().getStringArray(R.array.wrapper_graphics_driver_version_entries);

        for (String version : wrapperDefaultVersions) {
            if (GPUInformation.isDriverSupported(version, context))
                wrapperVersions.add(version);
        }
        
        // Add installed versions from AdrenotoolsManager
        AdrenotoolsManager adrenotoolsManager = new AdrenotoolsManager(context);
        wrapperVersions.addAll(adrenotoolsManager.enumarateInstalledDrivers());

        // Set the adapter and select the initial version
        ArrayAdapter<String> wrapperAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, wrapperVersions);
        
        sVersion.setAdapter(wrapperAdapter);
        
        // We can start logging selected graphics driver and initial version
        Log.d(TAG, "Graphics driver: " + graphicsDriver);
        Log.d(TAG, "Initial version: " + initialVersion);

        loadGPUNameSpinner(context, sGPUName);

        // Use the custom selection logic
        if ("panvk27".equals(initialVersion)) initialVersion = "panvk-jimvulkan"; // renamed package
        setSpinnerSelectionWithFallback(sVersion, initialVersion, graphicsDriver);
        AppUtils.setSpinnerSelectionFromValue(sVulkanVersion, vulkanVersion);
        AppUtils.setSpinnerSelectionFromValue(sGPUName, gpuName);
        AppUtils.setSpinnerSelectionFromNumber(sMaxDeviceMemory, maxDeviceMemory);
        AppUtils.setSpinnerSelectionFromValue(sPresentMode, presentMode);
        AppUtils.setSpinnerSelectionFromValue(sResourceType, selectedResourceType);

        // We can log the spinner values now
        Log.d(TAG, "Spinner selected position: " + sVersion.getSelectedItemPosition());
        Log.d(TAG, "Spinner selected value: " + sVersion.getSelectedItem());
    }

    private void setSpinnerSelectionWithFallback(Spinner spinner, String version, String graphicsDriver) {
        // First, attempt to find an exact match (case-insensitive)
        for (int i = 0; i < spinner.getCount(); i++) {
            String item = spinner.getItemAtPosition(i).toString();
            if (item.equalsIgnoreCase(version)) {
                spinner.setSelection(i);
                return;
            }
        }

        AppUtils.setSpinnerSelectionFromValue(spinner, GPUInformation.isDriverSupported(DefaultVersion.WRAPPER_ADRENO, getContext()) ? DefaultVersion.WRAPPER_ADRENO : DefaultVersion.WRAPPER);
    }

    private static int backendToIndex(String backend) {
        return com.winlator.cmod.container.Container.OPENGL_ZINK.equals(backend) ? 1 : 0;
    }

    private static String indexToBackend(int index) {
        return index == 1
                ? com.winlator.cmod.container.Container.OPENGL_ZINK
                : com.winlator.cmod.container.Container.OPENGL_GLADIO;
    }
}
