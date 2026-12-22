package net.kdt.pojavlaunch.value.launcherprofiles;

import androidx.annotation.Keep;
import java.util.LinkedHashMap;
import java.util.Map;
import com.google.gson.annotations.SerializedName;

@Keep
public class MinecraftProfile {

	public static String LATEST_RELEASE = "latest-release";
	public static String LATEST_SNAPSHOT= "latest-snapshot";

	public String name;
	public String type;
	public String created;
	public String lastUsed;
	public String icon;
	public String lastVersionId;
	public String gameDir;
	public String javaDir;
	public String javaArgs;
	public String logConfig;
	public boolean logConfigIsXML;
	public String pojavRendererName;
	public boolean useANGLE;
	// Null means a pre-toggle profile. Leave its original Fabric behavior untouched.
	public Boolean controllerSupport;
	// All managed mods share a loader. Read profiles saved by the original controller toggle.
	@SerializedName(value = "modBaseVersion", alternate = "controllerBaseVersion")
	public String modBaseVersion;
	public Boolean sodiumSupport;
	public boolean incrementalBackups;
	public String sodiumJar;
	// Keep standalone Sodium intact while Iris uses its own compatible pair.
	public boolean shaderSupport;
	public String shaderPack;
	public String irisJar;
	public String shaderSodiumJar;
	public Map<String, Boolean> performanceMods = new LinkedHashMap<>();
	public Map<String, String> performanceJars = new LinkedHashMap<>();
	public String[] controllerJars;
	public String controlFile;
	public MinecraftResolution[] resolution;


	public static MinecraftProfile createTemplate(){
		MinecraftProfile TEMPLATE = new MinecraftProfile();
		TEMPLATE.name = "";
		TEMPLATE.lastVersionId = LATEST_RELEASE;
		return TEMPLATE;
	}

	public static MinecraftProfile getDefaultProfile(){
		MinecraftProfile defaultProfile = new MinecraftProfile();
		defaultProfile.name = "Default";
		defaultProfile.lastVersionId = "1.7.10";
		return defaultProfile;
	}

	public MinecraftProfile(){}

	public MinecraftProfile(MinecraftProfile profile){
		name = profile.name;
		type = profile.type;
		created = profile.created;
		lastUsed = profile.lastUsed;
		icon = profile.icon;
		lastVersionId = profile.lastVersionId;
		gameDir = profile.gameDir;
		javaDir = profile.javaDir;
		javaArgs = profile.javaArgs;
		logConfig = profile.logConfig;
		logConfigIsXML = profile.logConfigIsXML;
		pojavRendererName = profile.pojavRendererName;
		controlFile = profile.controlFile;
		resolution = profile.resolution;
		useANGLE = profile.useANGLE;
		controllerSupport = profile.controllerSupport;
		modBaseVersion = profile.modBaseVersion;
		sodiumSupport = profile.sodiumSupport;
		incrementalBackups = profile.incrementalBackups;
		sodiumJar = profile.sodiumJar;
		shaderSupport = profile.shaderSupport;
		shaderPack = profile.shaderPack;
		irisJar = profile.irisJar;
		shaderSodiumJar = profile.shaderSodiumJar;
		if (profile.performanceMods != null) performanceMods.putAll(profile.performanceMods);
		if (profile.performanceJars != null) performanceJars.putAll(profile.performanceJars);
		controllerJars = profile.controllerJars == null ? null : profile.controllerJars.clone();
	}
}
