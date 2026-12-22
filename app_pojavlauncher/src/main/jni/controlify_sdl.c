// Controlify 4.0/4.1 eagerly resolves SDL3 development APIs. Link the launcher
// SDL3 as a dependency so a lookup on this handle also sees its real exports.
// Never load a second SDL runtime or claim support for absent hardware.
#include <stdbool.h>

typedef struct SDL_Joystick SDL_Joystick;
typedef struct SDL_Gamepad SDL_Gamepad;
typedef unsigned int Id;
typedef void (*PropertyCallback)(void *, Id, const char *);
extern bool SDL_EnumerateProperties(Id, PropertyCallback, void *);
extern Id SDL_GetJoystickID(SDL_Joystick *);
extern SDL_Gamepad *SDL_GetGamepadFromID(Id);
extern bool SDL_GamepadHasSensor(SDL_Gamepad *, int);
extern bool SDL_GamepadSensorEnabled(SDL_Gamepad *, int);
extern float SDL_GetGamepadSensorDataRate(SDL_Gamepad *, int);
extern bool SDL_SetGamepadSensorEnabled(SDL_Gamepad *, int, bool);
extern bool SDL_GetGamepadSensorData(SDL_Gamepad *, int, float *, int);

static void count_property(void *data, Id props, const char *name) {
    (void)props;
    (void)name;
    ++*(int *)data;
}

int SDL_GetNumProperties(Id props) {
    int count = 0;
    return SDL_EnumerateProperties(props, count_property, &count) ? count : -1;
}

// SDL 3.4 exposes sensors on opened gamepads, not generic joystick handles.
static SDL_Gamepad *as_gamepad(SDL_Joystick *joystick) {
    Id id = joystick ? SDL_GetJoystickID(joystick) : 0;
    return id ? SDL_GetGamepadFromID(id) : 0;
}

bool SDL_JoystickHasSensor(SDL_Joystick *joystick, int type) {
    SDL_Gamepad *pad = as_gamepad(joystick);
    return pad && SDL_GamepadHasSensor(pad, type);
}

bool SDL_JoystickSensorEnabled(SDL_Joystick *joystick, int type) {
    SDL_Gamepad *pad = as_gamepad(joystick);
    return pad && SDL_GamepadSensorEnabled(pad, type);
}

float SDL_GetJoystickSensorDataRate(SDL_Joystick *joystick, int type) {
    SDL_Gamepad *pad = as_gamepad(joystick);
    return pad ? SDL_GetGamepadSensorDataRate(pad, type) : 0.0f;
}

bool SDL_SetJoystickSensorEnabled(SDL_Joystick *joystick, int type, bool enabled) {
    SDL_Gamepad *pad = as_gamepad(joystick);
    return pad && SDL_SetGamepadSensorEnabled(pad, type, enabled);
}

bool SDL_GetJoystickSensorData(SDL_Joystick *joystick, int type, float *data, int count) {
    SDL_Gamepad *pad = as_gamepad(joystick);
    return pad && SDL_GetGamepadSensorData(pad, type, data, count);
}

// No capacitive touch or audio device container IDs in the bundled SDL.
bool SDL_GamepadHasCapSense(SDL_Gamepad *pad, int button) {
    (void)pad;
    (void)button;
    return false;
}

bool SDL_GetGamepadCapSense(SDL_Gamepad *pad, int button) {
    (void)pad;
    (void)button;
    return false;
}

Id SDL_GetAudioDeviceProperties(Id device) {
    (void)device;
    return 0;
}

// There is no nonblocking lock in this SDL. Never pretend to own the lock.
bool SDL_TryLockJoysticks(void) {
    return false;
}
