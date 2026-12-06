"""Classify the full OSV report and compare runtime exposure with the base."""

from collections import Counter, defaultdict
import csv
import json
from pathlib import Path
import sys
from urllib.parse import quote, unquote


PRODUCTION = {"compile", "runtime", "provided", "system"}
BUILD_ONLY = {"annotationProcessor"}
BLOCKING = {"alta", "crítica", "desconhecida"}


def read(path):
    return json.loads(path.read_text(encoding="utf-8"))


def coordinate(purl):
    if not purl.startswith("pkg:maven/"):
        raise ValueError(f"Identificador fora do ecossistema Maven: {purl}")
    namespace, name = unquote(purl.removeprefix("pkg:maven/").split("?", 1)[0]).split("/", 1)
    artifact, version = name.rsplit("@", 1)
    return f"{namespace}:{artifact}", version


def maven_tree(path):
    dependencies = defaultdict(lambda: {"scopes": set(), "direct": False})

    def visit(node, direct):
        scope = node["scope"]
        if scope not in PRODUCTION | BUILD_ONLY | {"test"}:
            raise ValueError(f"Escopo Maven inesperado em {path}: {scope!r}")
        item = dependencies[(f"{node['groupId']}:{node['artifactId']}", node["version"])]
        item["scopes"].add(scope)
        item["direct"] |= direct
        for child in node.get("children", []):
            visit(child, False)

    for child in read(path).get("children", []):
        visit(child, True)
    return dependencies


def prepare_bom(directory):
    path = directory / "bom.json"
    original = read(path)
    components = original["components"]
    present = {coordinate(component["purl"]) for component in components}
    dependencies = maven_tree(directory / "tree.json")
    missing = dependencies.keys() - present
    for name, version in sorted(missing):
        if not dependencies[(name, version)]["scopes"] <= BUILD_ONLY:
            raise ValueError(f"Dependência ausente no SBOM de {directory}: {name} {version}")
        namespace, artifact = name.split(":", 1)
        components.append({"type": "library", "group": namespace, "name": artifact, "version": version,
                           "purl": f"pkg:maven/{quote(namespace, safe='')}/{quote(artifact, safe='')}@{quote(version, safe='')}"})
    (directory / "resolved.cdx.json").write_text(json.dumps(original, ensure_ascii=False), encoding="utf-8")


def severity(group, records):
    score = group.get("max_severity")
    if score not in (None, "") and (float(score) > 0 or any(record.get("severity") for record in records)):
        score = float(score)
        return ("crítica" if score >= 9 else "alta" if score >= 7 else
                "média" if score >= 4 else "baixa"), score
    labels = {"LOW": "baixa", "MODERATE": "média", "MEDIUM": "média", "HIGH": "alta", "CRITICAL": "crítica"}
    reported = {record.get("database_specific", {}).get("severity") for record in records}
    return next((labels[label] for label in ("CRITICAL", "HIGH", "MODERATE", "MEDIUM", "LOW") if label in reported),
                "desconhecida"), ""


def findings(persistent_report, scan_results):
    for bom_path in sorted(persistent_report.glob("*/*/resolved.cdx.json")):
        revision, module = bom_path.parts[-3:-1]
        expected = {coordinate(component["purl"]) for component in read(bom_path).get("components", [])}
        dependencies = maven_tree(bom_path.with_name("tree.json"))
        packages = scan_results.pop(bom_path.resolve())
        actual = {(entry["package"]["name"], entry["package"]["version"]) for entry in packages}
        if not expected or expected != actual or expected != dependencies.keys():
            raise ValueError(f"Cobertura incompleta ou divergente em {revision}/{module}: "
                             f"SBOM={len(expected)}, OSV={len(actual)}, árvore={len(dependencies)}")
        for entry in packages:
            name, version = entry["package"]["name"], entry["package"]["version"]
            records = {record["id"]: record for record in entry.get("vulnerabilities", [])}
            associations = set()
            for group in entry.get("groups", []):
                ids = set(group["ids"])
                aliases = ids | set(group.get("aliases", []))
                members = [records[advisory] for advisory in ids]
                associations.update(ids)
                level, score = severity(group, members)
                dependency = dependencies[(name, version)]
                scopes = dependency["scopes"]
                usage = "produção" if scopes & PRODUCTION else "build" if scopes & BUILD_ONLY else "teste"
                fixed = {event["fixed"] for record in members for affected in record.get("affected", [])
                         if affected["package"]["name"] == name for affected_range in affected.get("ranges", [])
                         if affected_range["type"] != "GIT" for event in affected_range["events"] if "fixed" in event}
                yield {
                    "revisao": revision, "modulo": module, "pacote": name, "versao": version,
                    "origem": "direta" if dependency["direct"] else "transitiva",
                    "uso": usage, "escopos_maven": ", ".join(sorted(scopes)),
                    "gravidade": level, "cvss_maximo": score, "ids_osv": ", ".join(sorted(ids)),
                    "aliases": ", ".join(sorted(aliases)),
                    "correcao": ", ".join(sorted(fixed)) if fixed else "não indicada no OSV",
                }
            if associations != records.keys():
                raise ValueError(f"OSV retornou avisos sem agrupamento para {revision}/{module}/{name}")
    if scan_results:
        raise ValueError("OSV retornou SBOMs fora do inventário esperado")


def relevant(row):
    return row["uso"] == "produção" and row["gravidade"] in BLOCKING


def key(row):
    return row["modulo"], row["pacote"], row["versao"]


def aliases(row):
    return set(row["aliases"].split(", "))


def main(report_dir, scanner_exit):
    if scanner_exit not in (0, 1):
        raise ValueError(f"OSV falhou com código {scanner_exit}")
    document = read(report_dir / "osv.json")
    sources = document["results"]
    scan_results = {Path(source["source"]["path"]).resolve(): source["packages"] for source in sources}
    if len(sources) != 16 or len(scan_results) != 16:
        raise ValueError("São exigidos oito SBOMs distintos para cada revisão")
    rows = list(findings(report_dir, scan_results))
    if (scanner_exit == 1) != bool(rows):
        raise ValueError("Código de saída do OSV diverge do conteúdo do relatório")

    baseline = defaultdict(set)
    baseline_relevant = defaultdict(set)
    for row in rows:
        if row["revisao"] == "base":
            baseline[key(row)].update(aliases(row))
            if relevant(row):
                baseline_relevant[key(row)].update(aliases(row))

    for row in rows:
        existing = bool(aliases(row) & baseline[key(row)])
        blocking = row["revisao"] == "candidate" and relevant(row) and not (aliases(row) & baseline_relevant[key(row)])
        row["resultado"] = ("bloqueia" if blocking else "base" if row["revisao"] == "base" else
                            "preexistente" if existing else "novo, informativo")

    fields = (
        "revisao", "modulo", "pacote", "versao", "origem", "uso", "escopos_maven",
        "gravidade", "cvss_maximo", "ids_osv", "aliases", "correcao", "resultado",
    )
    with (report_dir / "classification.csv").open("w", newline="", encoding="utf-8-sig") as target:
        writer = csv.DictWriter(target, fieldnames=fields)
        writer.writeheader()
        writer.writerows(rows)

    print("## Comparação de vulnerabilidades Maven")
    print(f"\nCódigo original do OSV: `{scanner_exit}`.")
    print("\nCada combinação de módulo, pacote, versão e grupo OSV conta uma vez.")
    counts = Counter(row["resultado"] for row in rows)
    for label in ("base", "preexistente", "novo, informativo", "bloqueia"):
        print(f"- {label}: {counts[label]}")
    return int(counts["bloqueia"] > 0)


if __name__ == "__main__":
    if sys.argv[1] == "prepare":
        prepare_bom(Path(sys.argv[2]))
    else:
        sys.exit(main(Path(sys.argv[1]), int(sys.argv[2])))
