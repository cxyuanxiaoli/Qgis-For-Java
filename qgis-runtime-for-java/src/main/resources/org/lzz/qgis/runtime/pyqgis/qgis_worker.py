#!/usr/bin/env python3
"""Minimal long-lived PyQGIS worker.

The worker initializes QGIS and the Processing framework once, then serves JSON Lines
requests on stdin and writes JSON Lines responses to stdout. Native and Python stdout
is redirected to stderr so protocol output stays clean.

Protocol (v1)
-------------
Handshake (worker -> client):
    {"type":"ready","protocol":1,"qgisVersion":"...","algorithmCount":N,"initMs":N}
    {"type":"fatal","error":{"code":"WORKER_INIT_FAILED","message":"..."}}

Requests (client -> worker):
    {"id":"1","method":"ping"}
    {"id":"2","method":"providers"}
    {"id":"3","method":"list"}
    {"id":"3","method":"help","algorithmId":"native:buffer"}
    {"id":"4","method":"execute","algorithmId":"native:centroids",
     "parameters":{"INPUT":"in.geojson","OUTPUT":"out.geojson"}}

Responses (worker -> client):
    {"id":"1","ok":true,"result":{...}}
    {"id":"1","ok":false,"error":{"code":"...","message":"..."}}
"""

import configparser
import json
import os
import platform
import sys
import time
import traceback

PROTOCOL_VERSION = 1


class WorkerError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code
        self.message = message


def setup_protocol():
    """Use a duplicate of the original stdout for protocol frames and send everything else to stderr."""
    protocol_fd = os.dup(1)
    os.dup2(2, 1)
    protocol = os.fdopen(protocol_fd, "w", encoding="utf-8", buffering=1, newline="\n")
    sys.stdout = sys.stderr
    return protocol


def reconfigure_standard_streams():
    for stream, errors in ((sys.stdin, "replace"), (sys.stderr, "replace")):
        try:
            stream.reconfigure(encoding="utf-8", errors=errors)
        except Exception:
            pass


def bootstrap_sys_path():
    """Locate the qgis Python package from QGIS_PREFIX_PATH when the interpreter is not pre-configured."""
    prefix = os.environ.get("QGIS_PREFIX_PATH")
    if not prefix:
        return
    for relative in ("python", "python/plugins"):
        candidate = os.path.join(prefix, relative)
        if os.path.isdir(candidate) and candidate not in sys.path:
            sys.path.insert(0, candidate)


def complete_grass_environment():
    """For an OSGeo4W layout, derive the GRASS variables before Processing providers are initialized."""
    if os.environ.get("GISBASE"):
        return
    prefix = os.environ.get("QGIS_PREFIX_PATH")
    if not prefix:
        return
    app_dir = os.path.normpath(os.path.abspath(prefix))
    apps_dir = os.path.dirname(app_dir)
    if os.path.basename(apps_dir).lower() != "apps":
        return
    root = os.path.dirname(apps_dir)
    grass_parent = os.path.join(apps_dir, "grass")
    if not os.path.isdir(grass_parent):
        return
    grass_dirs = sorted(
        name
        for name in os.listdir(grass_parent)
        if name.lower().startswith("grass") and os.path.isdir(os.path.join(grass_parent, name))
    )
    if not grass_dirs:
        return
    grass = os.path.join(grass_parent, grass_dirs[-1])
    python_name = "python3.exe" if os.name == "nt" else "python3"
    os.environ.setdefault("GISBASE", grass)
    os.environ.setdefault("GRASS_COMPATIBILITY_TEST", "0")
    os.environ.setdefault("GRASS_PYTHON", os.path.join(root, "bin", python_name))
    os.environ.setdefault("GRASS_PROJSHARE", os.path.join(root, "share", "proj"))
    os.environ.setdefault("FONTCONFIG_FILE", os.path.join(grass, "etc", "fonts.conf"))
    python_entries = [os.path.join(grass, "etc", "python"), os.path.join(app_dir, "python")]
    existing_python_path = os.environ.get("PYTHONPATH")
    if existing_python_path:
        python_entries.append(existing_python_path)
    os.environ["PYTHONPATH"] = os.pathsep.join(python_entries)
    grass_bins = os.pathsep.join([os.path.join(grass, "lib"), os.path.join(grass, "bin")])
    existing_path = os.environ.get("PATH", "")
    os.environ["PATH"] = grass_bins + (os.pathsep + existing_path if existing_path else "")


def to_json_value(value):
    if value is None or isinstance(value, (bool, int, float, str)):
        return value
    if isinstance(value, (list, tuple)):
        return [to_json_value(item) for item in value]
    if isinstance(value, dict):
        return {str(key): to_json_value(item) for key, item in value.items()}
    return str(value)


class QgisWorker:
    def __init__(self):
        self.app = None
        self.registry = None
        self.qgis_version = "unknown"
        self._plugin_instances = []
        self.loaded_plugins = []
        self._versions = None

    def initialize(self):
        os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")
        complete_grass_environment()
        bootstrap_sys_path()
        from qgis.PyQt.QtCore import QCoreApplication

        QCoreApplication.setOrganizationName("QGIS")
        QCoreApplication.setApplicationName("QGIS3")
        from qgis.core import Qgis, QgsApplication

        self.app = QgsApplication([], False)
        self.app.initQgis()
        try:
            self.qgis_version = Qgis.QGIS_VERSION
        except Exception:
            self.qgis_version = "unknown"

        plugins_dir = os.path.join(QgsApplication.prefixPath(), "python", "plugins")
        if os.path.isdir(plugins_dir) and plugins_dir not in sys.path:
            sys.path.insert(0, plugins_dir)
        from processing.core.Processing import Processing

        Processing.initialize()
        self.registry = QgsApplication.processingRegistry()
        self._load_processing_plugins(QgsApplication)

    def _load_processing_plugins(self, QgsApplication):
        """Load enabled plugins that declare hasProcessingProvider=yes (same contract qgis_process uses)."""
        from qgis.PyQt.QtCore import QSettings

        prefix = QgsApplication.prefixPath()
        profile_dir = QgsApplication.qgisSettingsDirPath()
        system_plugins = os.path.join(prefix, "python", "plugins")
        user_plugins = os.path.join(profile_dir, "python", "plugins")
        plugin_dirs = [directory for directory in (system_plugins, user_plugins) if os.path.isdir(directory)]
        for directory in plugin_dirs:
            if directory not in sys.path:
                sys.path.append(directory)

        candidates = {}
        for directory in plugin_dirs:
            try:
                names = sorted(os.listdir(directory))
            except OSError as exc:
                print("[worker] cannot list plugin directory '%s': %s" % (directory, exc), file=sys.stderr)
                continue
            for name in names:
                plugin_dir = os.path.join(directory, name)
                metadata = os.path.join(plugin_dir, "metadata.txt")
                if not (os.path.isfile(os.path.join(plugin_dir, "__init__.py")) and os.path.isfile(metadata)):
                    continue
                parser = configparser.ConfigParser(interpolation=None)
                try:
                    parser.read(metadata, encoding="utf-8")
                    has_provider = parser.get("general", "hasProcessingProvider", fallback="no")
                except Exception:
                    continue
                if str(has_provider).strip().lower() == "yes" and name not in candidates:
                    candidates[name] = plugin_dir

        try:
            settings = QSettings()
        except Exception:
            settings = None

        for package in sorted(candidates):
            if package == "processing":
                continue  # already initialized through Processing.initialize()
            enabled = False
            if settings is not None:
                try:
                    enabled = bool(settings.value("PythonPlugins/" + package, False, type=bool))
                except Exception:
                    enabled = str(settings.value("PythonPlugins/" + package, "false")).strip().lower() == "true"
            if not enabled:
                continue
            try:
                module = __import__(package)
                instance = module.classFactory(None)
                if not hasattr(instance, "initProcessing"):
                    print(
                        "[worker] plugin '%s' has no initProcessing(); skipped" % package,
                        file=sys.stderr,
                    )
                    continue
                instance.initProcessing()
                self._plugin_instances.append(instance)
                self.loaded_plugins.append(package)
            except Exception as exc:
                print("[worker] plugin '%s' could not be loaded: %s" % (package, exc), file=sys.stderr)

    def algorithm_count(self):
        return sum(1 for algorithm in self.registry.algorithms() if not self._is_standalone_unavailable(algorithm))

    @staticmethod
    def _short_description(algorithm):
        try:
            return algorithm.shortDescription() or ""
        except Exception:
            try:
                return algorithm.shortHelpString() or ""
            except Exception:
                return ""

    @staticmethod
    def _is_standalone_unavailable(algorithm):
        from qgis.core import QgsProcessingAlgorithm

        flag = getattr(QgsProcessingAlgorithm, "FlagNotAvailableInStandaloneTool", 0)
        try:
            return bool(int(flag) & int(algorithm.flags()))
        except Exception:
            return False

    def shutdown(self):
        if self.app is not None:
            try:
                self.app.exitQgis()
            except Exception:
                pass

    # ------------------------------------------------------------------ helpers

    def _find_algorithm(self, algorithm_id):
        if not isinstance(algorithm_id, str) or not algorithm_id.strip():
            raise WorkerError("INVALID_REQUEST", "algorithmId must be a non-blank string")
        algorithm = self.registry.algorithmById(algorithm_id)
        if algorithm is None:
            raise WorkerError("ALGORITHM_NOT_FOUND", "algorithm '%s' is not registered" % algorithm_id)
        if self._is_standalone_unavailable(algorithm):
            raise WorkerError(
                "ALGORITHM_NOT_AVAILABLE",
                'The "%s" algorithm is not available for use outside of the QGIS desktop application'
                % algorithm_id,
            )
        return algorithm

    @staticmethod
    def _is_optional(definition):
        from qgis.core import QgsProcessingParameterDefinition

        return bool(definition.flags() & QgsProcessingParameterDefinition.FlagOptional)

    @staticmethod
    def _is_advanced(definition):
        from qgis.core import QgsProcessingParameterDefinition

        return bool(definition.flags() & QgsProcessingParameterDefinition.FlagAdvanced)

    def _is_required(self, definition):
        return (not self._is_optional(definition)) and definition.defaultValue() is None

    def _new_feedback(self):
        from qgis.core import QgsProcessingFeedback

        class CollectingFeedback(QgsProcessingFeedback):
            def __init__(self):
                super().__init__()
                self.errors = []

            def reportError(self, message, fatalError=False):
                self.errors.append(str(message))

            def pushWarning(self, message):
                # Warnings are not fatal; keep them out of protocol stdout.
                print("[worker warning] %s" % message, file=sys.stderr)

        return CollectingFeedback()

    @staticmethod
    def _enum_label(options, value, name):
        if isinstance(value, bool):
            raise WorkerError("PARAM_INVALID", "parameter '%s' expects an enum value" % name)
        if isinstance(value, int):
            if 0 <= value < len(options):
                return options[value]
            raise WorkerError("PARAM_INVALID", "parameter '%s' enum index out of range: %s" % (name, value))
        if isinstance(value, str):
            if value in options:
                return value
            lowered = value.strip().lower()
            for option in options:
                if str(option).lower() == lowered:
                    return option
            try:
                index = int(value.strip())
            except ValueError:
                raise WorkerError(
                    "PARAM_INVALID",
                    "parameter '%s' must be one of %s, got '%s'" % (name, options, value),
                )
            if 0 <= index < len(options):
                return options[index]
            raise WorkerError("PARAM_INVALID", "parameter '%s' enum index out of range: %s" % (name, value))
        raise WorkerError("PARAM_INVALID", "parameter '%s' enum value must be a label or index" % name)

    @staticmethod
    def _enum_index(options, value, name):
        if isinstance(value, bool):
            raise WorkerError("PARAM_INVALID", "parameter '%s' expects an enum value" % name)
        if isinstance(value, int):
            if 0 <= value < len(options):
                return value
            raise WorkerError("PARAM_INVALID", "parameter '%s' enum index out of range: %s" % (name, value))
        if isinstance(value, str):
            if value in options:
                return options.index(value)
            lowered = value.strip().lower()
            for index, option in enumerate(options):
                if str(option).lower() == lowered:
                    return index
            try:
                index = int(value.strip())
            except ValueError:
                raise WorkerError(
                    "PARAM_INVALID",
                    "parameter '%s' must be one of %s, got '%s'" % (name, options, value),
                )
            if 0 <= index < len(options):
                return index
            raise WorkerError("PARAM_INVALID", "parameter '%s' enum index out of range: %s" % (name, value))
        raise WorkerError("PARAM_INVALID", "parameter '%s' enum value must be a label or index" % name)

    def _normalize_value(self, definition, value):
        param_type = definition.type()
        name = definition.name()
        if param_type == "enum":
            options = [str(option) for option in (definition.options() or [])]
            static_strings = False
            if hasattr(definition, "usesStaticStrings"):
                try:
                    static_strings = bool(definition.usesStaticStrings())
                except Exception:
                    static_strings = False
            converter = self._enum_label if static_strings else self._enum_index
            if isinstance(value, list):
                return [converter(options, item, name) for item in value]
            return converter(options, value, name)
        if param_type == "boolean":
            if isinstance(value, bool):
                return value
            if isinstance(value, str) and value.strip().lower() in ("true", "false"):
                return value.strip().lower() == "true"
            raise WorkerError("PARAM_INVALID", "parameter '%s' expects a boolean" % name)
        if param_type in ("number", "distance", "integer") and isinstance(value, str):
            text = value.strip()
            try:
                return int(text)
            except ValueError:
                try:
                    return float(text)
                except ValueError:
                    raise WorkerError("PARAM_INVALID", "parameter '%s' expects a number, got '%s'" % (name, value))
        return value

    def _normalize_parameters(self, algorithm, parameters):
        if parameters is None:
            parameters = {}
        if not isinstance(parameters, dict):
            raise WorkerError("INVALID_REQUEST", "parameters must be a JSON object")
        definitions = {definition.name(): definition for definition in algorithm.parameterDefinitions()}
        unknown = sorted(key for key in parameters if key not in definitions)
        if unknown:
            raise WorkerError(
                "PARAM_UNKNOWN",
                "unknown parameter(s) %s for algorithm '%s'; known=%s"
                % (unknown, algorithm.id(), sorted(definitions)),
            )
        normalized = {}
        for name, definition in definitions.items():
            if name not in parameters or parameters[name] is None:
                if self._is_required(definition):
                    raise WorkerError(
                        "PARAM_MISSING",
                        "required parameter '%s' is missing for algorithm '%s'" % (name, algorithm.id()),
                    )
                continue
            normalized[name] = self._normalize_value(definition, parameters[name])
        return normalized

    # ------------------------------------------------------------------ commands

    def list_providers(self):
        providers = []
        for provider in self.registry.providers() or []:
            if provider is None:
                continue
            try:
                visible = sum(1 for algorithm in provider.algorithms()
                              if not self._is_standalone_unavailable(algorithm))
            except Exception:
                visible = 0
            providers.append(self._provider_entry(provider, visible))
        providers.sort(key=lambda entry: entry["providerId"])
        return {"providers": providers}

    def _provider_entry(self, provider, algorithm_count):
        name = self._call(provider, "name", "") or ""
        long_name = self._call(provider, "longName", "") or ""
        version = self._call(provider, "version", None)
        raster_extensions = self._call(provider, "supportedOutputRasterLayerExtensions", []) or []
        vector_extensions = self._call(provider, "supportedOutputVectorLayerExtensions", []) or []
        table_extensions = self._call(provider, "supportedOutputTableExtensions", []) or []
        return {
            "providerId": self._call(provider, "id", "") or "",
            "name": name,
            "longName": long_name or name,
            "version": None if version is None else str(version),
            "active": bool(self._call(provider, "isActive", True)),
            "canBeActivated": bool(self._call(provider, "canBeActivated", False)),
            "algorithmCount": algorithm_count,
            "defaultRasterFileExtension": self._call(provider, "defaultRasterFileExtension", None),
            "defaultVectorFileExtension": self._call(provider, "defaultVectorFileExtension", None),
            "supportedOutputRasterExtensions": [str(item) for item in raster_extensions],
            "supportedOutputVectorExtensions": [str(item) for item in vector_extensions],
            "supportedOutputTableExtensions": [str(item) for item in table_extensions],
            "supportsNonFileBasedOutput": bool(self._call(provider, "supportsNonFileBasedOutput", False)),
        }

    @staticmethod
    def _algorithm_flags(algorithm):
        from qgis.core import QgsProcessingAlgorithm

        try:
            flags = int(algorithm.flags())
        except Exception:
            flags = 0

        def has(name):
            return bool(int(getattr(QgsProcessingAlgorithm, name, 0)) & flags)

        return {
            "deprecated": has("FlagDeprecated"),
            "canCancel": has("FlagCanCancel"),
            "hasKnownIssues": has("FlagKnownIssues"),
            "requiresMatchingCrs": has("FlagRequiresMatchingCrs"),
        }

    def _help_url(self, algorithm):
        url = self._call(algorithm, "helpUrl", "") or ""
        return url if str(url).strip() else None

    def _documentation_flags(self, algorithm):
        try:
            raw = int(algorithm.documentationFlags())
        except Exception:
            return []
        if raw == 0:
            return []
        names = []
        known = (
            (1, "regenerates_primary_key"),
            (2, "regenerates_primary_key_in_some_scenarios"),
        )
        for bit, wire_name in known:
            if raw & bit:
                names.append(wire_name)
        return names

    def _environment_versions(self):
        if self._versions is not None:
            return self._versions
        from qgis.core import Qgis
        from qgis.PyQt.QtCore import QT_VERSION_STR

        gdal_version = None
        proj_version = None
        try:
            from osgeo import gdal, osr
            gdal_version = getattr(gdal, "__version__", None)
            proj_version = "%d.%d.%d" % (
                osr.GetPROJVersionMajor(), osr.GetPROJVersionMinor(), osr.GetPROJVersionMicro())
        except Exception:
            pass
        self._versions = {
            "qgisVersion": self._call(Qgis, "version", None) or getattr(Qgis, "QGIS_VERSION", None),
            "qgisCodeRevision": None,
            "qtVersion": QT_VERSION_STR,
            "pythonVersion": platform.python_version(),
            "gdalVersion": gdal_version,
            "geosVersion": self._call(Qgis, "geosVersion", None),
            "projVersion": proj_version,
        }
        return self._versions

    def list_algorithms(self, excluded_providers=None):
        from qgis.core import QgsProcessingAlgorithm

        excluded = set(excluded_providers or ())
        entries = []
        for algorithm in self.registry.algorithms():
            provider = algorithm.provider()
            provider_id = provider.id() if provider is not None else ""
            if provider_id in excluded:
                continue  # skip excluded providers before any entry allocation
            if self._is_standalone_unavailable(algorithm):
                continue
            flags_info = self._algorithm_flags(algorithm)
            entries.append(
                {
                    "algorithmId": algorithm.id(),
                    "provider": provider_id,
                    "name": algorithm.displayName() or "",
                    "group": algorithm.group() or "",
                    "description": self._short_description(algorithm),
                    "tags": [str(tag) for tag in (algorithm.tags() or [])],
                    "deprecated": flags_info["deprecated"],
                    "canCancel": flags_info["canCancel"],
                    "hasKnownIssues": flags_info["hasKnownIssues"],
                    "helpUrl": self._help_url(algorithm),
                    "requiresMatchingCrs": flags_info["requiresMatchingCrs"],
                }
            )
        entries.sort(key=lambda entry: entry["algorithmId"])
        return {"algorithms": entries}

    @staticmethod
    def _call(definition, name, default=None):
        fn = getattr(definition, name, None)
        if fn is None:
            return default
        try:
            return fn()
        except Exception:
            return default

    @staticmethod
    def _to_int(value):
        if value is None:
            return None
        try:
            return int(value)
        except Exception:
            return None

    def _raw_definition(self, definition):
        """Collect constraint fields matching qgis_process help raw_definition keys."""
        param_type = definition.type() or ""
        raw = {}
        def put(key, value):
            if value is not None:
                raw[key] = value
        if param_type == "enum":
            put("options", [str(option) for option in (self._call(definition, "options", []) or [])])
            put("allow_multiple", bool(self._call(definition, "allowMultiple", False)))
        elif param_type in ("number", "distance", "area", "duration", "scale", "volume"):
            put("min", self._call(definition, "minimum"))
            put("max", self._call(definition, "maximum"))
            put("data_type", self._to_int(self._call(definition, "dataType")))
            if param_type in ("distance", "area", "duration"):
                put("default_unit", self._to_int(self._call(definition, "defaultUnit")))
                put("parent", self._call(definition, "parentParameterName"))
        elif param_type == "range":
            put("data_type", self._to_int(self._call(definition, "dataType")))
        elif param_type in ("source", "vector", "layer"):
            types = self._call(definition, "dataTypes", []) or []
            put("data_types", [code for code in (self._to_int(item) for item in types) if code is not None])
        elif param_type == "multilayer":
            put("layer_type", self._to_int(self._call(definition, "layerType")))
            put("min_inputs", self._to_int(self._call(definition, "minimumNumberInputs")))
        elif param_type in ("sink", "vectorDestination"):
            put("data_type", self._to_int(self._call(definition, "dataType")))
            put("create_by_default", bool(self._call(definition, "createByDefault", True)))
            if param_type == "sink":
                put("supports_append", bool(self._call(definition, "supportsAppend", False)))
            put("supports_non_file_outputs", bool(self._call(definition, "supportsNonFileBasedOutput", False)))
        elif param_type in ("rasterDestination", "pointCloudDestination", "vectorTileDestination", "folderDestination"):
            put("create_by_default", bool(self._call(definition, "createByDefault", True)))
            put("supports_non_file_outputs", bool(self._call(definition, "supportsNonFileBasedOutput", False)))
        elif param_type == "file":
            put("behavior", self._to_int(self._call(definition, "behavior")))
            put("filefilter", self._call(definition, "fileFilter"))
            put("extension", self._call(definition, "extension"))
        elif param_type == "fileDestination":
            put("file_filter", self._call(definition, "fileFilter"))
            put("create_by_default", bool(self._call(definition, "createByDefault", True)))
            put("supports_non_file_outputs", bool(self._call(definition, "supportsNonFileBasedOutput", False)))
        elif param_type == "band":
            put("allow_multiple", bool(self._call(definition, "allowMultiple", False)))
            put("parent_layer", self._call(definition, "parentLayerParameterName"))
        elif param_type in ("field", "attribute"):
            put("data_type", self._to_int(self._call(definition, "dataType")))
            put("allow_multiple", bool(self._call(definition, "allowMultiple", False)))
            if param_type == "field":
                put("default_to_all_fields", bool(self._call(definition, "defaultToAllFields", False)))
            else:
                put("default_to_all_attributes", bool(self._call(definition, "defaultToAllAttributes", False)))
            put("parent_layer", self._call(definition, "parentLayerParameterName"))
        elif param_type == "expression":
            put("expression_type", self._to_int(self._call(definition, "expressionType")))
            put("parent_layer", self._call(definition, "parentLayerParameterName"))
        elif param_type in ("aggregates", "fields_mapping"):
            put("parent_layer", self._call(definition, "parentLayerParameterName"))
        elif param_type == "layoutitem":
            put("item_type", self._to_int(self._call(definition, "itemType")))
            put("parent_layout", self._call(definition, "parentLayoutParameterName"))
        elif param_type == "meshdatasetgroups":
            put("mesh_layer", self._call(definition, "meshLayerParameterName"))
        elif param_type == "meshdatasettime":
            put("mesh_layer", self._call(definition, "meshLayerParameterName"))
            put("dataset_groups", self._call(definition, "datasetGroupParameterName"))
        elif param_type == "coordinateoperation":
            put("source_crs_parameter_name", self._call(definition, "sourceCrsParameterName"))
            put("dest_crs_parameter_name", self._call(definition, "destCrsParameterName"))
        elif param_type == "databaseschema":
            put("mParentConnectionParameterName", self._call(definition, "parentConnectionParameterName"))
        elif param_type == "databasetable":
            put("mParentConnectionParameterName", self._call(definition, "parentConnectionParameterName"))
            put("mParentSchemaParameterName", self._call(definition, "parentSchemaParameterName"))
            put("mAllowNewTableNames", bool(self._call(definition, "allowNewTableNames", False)))
        elif param_type == "matrix":
            put("headers", [str(header) for header in (self._call(definition, "headers", []) or [])])
            put("rows", self._to_int(self._call(definition, "numberRows")))
            put("fixed_number_rows", bool(self._call(definition, "hasFixedNumberRows", False)))
        elif param_type == "geometry":
            types = self._call(definition, "geometryTypes", []) or []
            put("geometrytypes", [code for code in (self._to_int(item) for item in types) if code is not None])
            put("multipart", bool(self._call(definition, "allowMultipart", True)))
        elif param_type == "color":
            put("opacityEnabled", bool(self._call(definition, "opacityEnabled", False)))
        return raw

    def help(self, algorithm_id):
        algorithm = self._find_algorithm(algorithm_id)
        parameters = []
        for definition in algorithm.parameterDefinitions():
            enum_values = []
            if definition.type() == "enum":
                try:
                    enum_values = [str(option) for option in (definition.options() or [])]
                except Exception:
                    enum_values = []
            parameter_type = None
            try:
                parameter_type = self.registry.parameterType(definition.type() or "")
            except Exception:
                parameter_type = None
            type_name = self._call(parameter_type, "name", "") or "" if parameter_type is not None else ""
            type_description = (
                self._call(parameter_type, "description", "") or "" if parameter_type is not None else "")
            parameters.append(
                {
                    "name": definition.name(),
                    "type": definition.type() or "unknown",
                    "description": definition.description() or "",
                    "required": not self._is_optional(definition),
                    "defaultValue": to_json_value(definition.defaultValue()),
                    "enumValues": enum_values,
                    "advanced": self._is_advanced(definition),
                    "destination": bool(definition.isDestination()),
                    "acceptableValues": [],
                    "metadata": {},
                    "rawDefinition": self._raw_definition(definition),
                    "typeName": type_name,
                    "typeDescription": type_description,
                }
            )
        outputs = []
        for definition in algorithm.outputDefinitions():
            outputs.append(
                {
                    "name": definition.name(),
                    "description": definition.description() or "",
                    "type": definition.type() or "",
                }
            )
        flags_info = self._algorithm_flags(algorithm)
        provider = algorithm.provider()
        return {
            "algorithmId": algorithm.id(),
            "name": algorithm.displayName() or algorithm.id(),
            "group": algorithm.group() or "",
            "description": self._short_description(algorithm),
            "parameters": parameters,
            "outputs": outputs,
            "tags": [str(tag) for tag in (algorithm.tags() or [])],
            "deprecated": flags_info["deprecated"],
            "canCancel": flags_info["canCancel"],
            "hasKnownIssues": flags_info["hasKnownIssues"],
            "helpUrl": self._help_url(algorithm),
            "requiresMatchingCrs": flags_info["requiresMatchingCrs"],
            "documentationFlags": self._documentation_flags(algorithm),
            "providerDetails": self._provider_entry(provider, 0) if provider is not None else None,
            "versions": self._environment_versions(),
        }

    def execute(self, request):
        algorithm = self._find_algorithm(request.get("algorithmId"))
        parameters = self._normalize_parameters(algorithm, request.get("parameters"))
        started = time.monotonic()
        feedback = self._new_feedback()
        outputs = {}
        success = False
        error_message = None
        try:
            from qgis.core import QgsProcessingContext

            context = QgsProcessingContext()
            result = algorithm.run(parameters, context, feedback)
            raw_results = {}
            ok = False
            if isinstance(result, tuple) and len(result) == 2:
                first, second = result
                if isinstance(first, dict) and isinstance(second, bool):
                    raw_results, ok = first, second
                elif isinstance(first, bool) and isinstance(second, dict):
                    ok, raw_results = first, second
                else:
                    raw_results, ok = first, bool(second)
            else:
                raw_results, ok = result, True
            success = bool(ok)
            if isinstance(raw_results, dict):
                outputs = {str(key): to_json_value(value) for key, value in raw_results.items()}
            if not success:
                error_message = "; ".join(feedback.errors) if feedback.errors else "algorithm returned failure"
            try:
                # Release layers loaded into the context so a long-lived worker does not accumulate them.
                context.temporaryLayerStore().removeAllMapLayers()
            except Exception:
                pass
        except Exception as exc:
            success = False
            outputs = {}
            message = str(exc) or exc.__class__.__name__
            if feedback.errors:
                joined = "; ".join(feedback.errors)
                if joined and joined not in message:
                    message = message + "; " + joined
            error_message = message
        return {
            "success": success,
            "outputs": outputs if success else {},
            "errorMessage": None if success else error_message,
            "durationMs": int((time.monotonic() - started) * 1000),
        }

    def handle(self, request):
        method = request.get("method")
        if method == "ping":
            return {"pong": True}
        if method == "providers":
            return self.list_providers()
        if method == "list":
            excluded = request.get("excludedProviders")
            if excluded is None:
                excluded = []
            if not isinstance(excluded, list) or any(not isinstance(item, str) for item in excluded):
                raise WorkerError("INVALID_REQUEST", "excludedProviders must be an array of strings")
            return self.list_algorithms(excluded)
        if method == "help":
            return self.help(request.get("algorithmId"))
        if method == "execute":
            return self.execute(request)
        raise WorkerError("UNKNOWN_METHOD", "unknown method: %r" % (method,))


def main():
    protocol = setup_protocol()
    reconfigure_standard_streams()

    def send(payload):
        protocol.write(json.dumps(payload, ensure_ascii=False) + "\n")
        protocol.flush()

    started = time.monotonic()
    worker = QgisWorker()
    try:
        worker.initialize()
        send(
            {
                "type": "ready",
                "protocol": PROTOCOL_VERSION,
                "qgisVersion": worker.qgis_version,
                "algorithmCount": worker.algorithm_count(),
                "loadedPlugins": list(worker.loaded_plugins),
                "initMs": int((time.monotonic() - started) * 1000),
            }
        )
    except Exception as exc:
        traceback.print_exc(file=sys.stderr)
        send({"type": "fatal", "error": {"code": "WORKER_INIT_FAILED", "message": str(exc)}})
        close_quietly(protocol)
        return 1

    try:
        for raw_line in sys.stdin:
            line = raw_line.strip()
            if not line:
                continue
            try:
                request = json.loads(line)
            except Exception as exc:
                send({"id": None, "ok": False, "error": {"code": "INVALID_REQUEST", "message": "invalid JSON: %s" % exc}})
                continue
            if not isinstance(request, dict):
                send({"id": None, "ok": False, "error": {"code": "INVALID_REQUEST", "message": "request must be a JSON object"}})
                continue
            request_id = request.get("id")
            try:
                result = worker.handle(request)
                send({"id": request_id, "ok": True, "result": result})
            except WorkerError as exc:
                send({"id": request_id, "ok": False, "error": {"code": exc.code, "message": exc.message}})
            except Exception as exc:
                traceback.print_exc(file=sys.stderr)
                send(
                    {
                        "id": request_id,
                        "ok": False,
                        "error": {"code": "INTERNAL", "message": "%s: %s" % (exc.__class__.__name__, exc)},
                    }
                )
    finally:
        worker.shutdown()
        close_quietly(protocol)
    return 0


def close_quietly(stream):
    try:
        stream.close()
    except Exception:
        pass


if __name__ == "__main__":
    sys.exit(main())
