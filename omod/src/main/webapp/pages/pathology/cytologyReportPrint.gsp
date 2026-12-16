<%
    // The logo is an image of this module, or else a URL
    def logoUrl = logo ? ((logo.startsWith("http") || logo.startsWith("/")) ? logo : ui.resourceLink("rwandaemr", logo)) : null
    def text = { value -> ui.encodeHtmlContent(value ?: "") }
%>
<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8"/>
    <title>${ ui.message("rwandaemr.cytology.print.pageTitle") } ${ accessionNumber ? ui.encodeHtmlContent(accessionNumber) : "" }</title>
    <style>
        @page { size: A4; margin: 14mm 16mm; }
        body { font-family: Georgia, "Times New Roman", serif; color: #111; font-size: 14px; margin: 0; background: #fff; }
        .pr-sheet { max-width: 780px; margin: 20px auto; padding: 0 16px; }
        .pr-top { display: flex; justify-content: space-between; align-items: flex-start; }
        .pr-logo img { height: 100px; }
        .pr-logo .pr-facility { font-size: 18px; font-weight: bold; }
        .pr-lab { text-align: left; font-size: 15px; line-height: 1.3; }
        .pr-lab .pr-big { font-family: Arial, Helvetica, sans-serif; font-size: 21px; }
        h1 { text-align: center; font-size: 24px; margin: 10px 0 0; padding-bottom: 4px; border-bottom: 1.5px solid #111; }
        h2 { font-size: 17px; margin: 20px 0 6px; padding-bottom: 2px; border-bottom: 1px solid #999; }
        .pr-patient { display: flex; justify-content: space-between; padding: 12px 0 8px; border-bottom: 1.5px solid #111; }
        .pr-patient > div { width: 48%; }
        .pr-patient p { margin: 0 0 8px; }
        .pr-label { font-weight: bold; }
        .pr-section { margin-top: 10px; }
        .pr-section .pr-label { display: block; margin-bottom: 3px; }
        .pr-text { white-space: pre-wrap; line-height: 1.35; min-height: 1.2em; }
        .pr-validated { margin-top: 30px; font-size: 15px; }
        .pr-footer { margin-top: 24px; font-size: 11px; color: #777; text-align: center; font-family: Arial, Helvetica, sans-serif; }
        .pr-toolbar { text-align: center; margin: 14px 0; font-family: Arial, Helvetica, sans-serif; }
        .pr-toolbar button { font-size: 14px; padding: 8px 18px; cursor: pointer; margin: 0 4px; }
        .pr-toolbar .pr-hint { color: #607d8b; font-size: 12px; margin-top: 6px; }
        .pr-empty { padding: 30px; text-align: center; color: #607d8b; font-family: Arial, Helvetica, sans-serif; }
        @media print { .pr-toolbar { display: none; } .pr-sheet { margin: 0 auto; } }
    </style>
    ${ labResultsStyle ?: "" }
</head>
<body>
<% if (!authorized) { %>
    <div class="pr-empty">${ ui.message("rwandaemr.pathology.print.notAuthorized") }</div>
<% } else if (error) { %>
    <div class="pr-empty">${ ui.encodeHtmlContent(error) }</div>
<% } else { %>
    <div class="pr-toolbar">
        <button type="button" onclick="window.print()">${ ui.message("rwandaemr.pathology.print.print") }</button>
        <button type="button" onclick="window.close()">${ ui.message("rwandaemr.pathology.print.close") }</button>
        <div class="pr-hint">${ ui.message("rwandaemr.pathology.print.pdfHint") }</div>
    </div>
    <div class="pr-sheet">
        <div class="pr-top">
            <div class="pr-logo">
                <% if (logoUrl) { %>
                    <img src="${ ui.encodeHtmlAttribute(logoUrl) }" alt="${ ui.encodeHtmlAttribute(facility ?: "") }"/>
                <% } else { %>
                    <div class="pr-facility">${ text(facility) }</div>
                <% } %>
            </div>
            <div class="pr-lab">
                <% if (labPhoneNumber) { %>
                    <div>${ ui.message("rwandaemr.pathology.print.labPhoneNumber") } <span class="pr-big">${ text(labPhoneNumber) }</span></div>
                <% } %>
                <div>${ ui.message("rwandaemr.pathology.print.accessionNumber") } <span class="pr-big">${ text(accessionNumber) }</span></div>
            </div>
        </div>

        <h1>${ ui.message("rwandaemr.cytology.print.title") }</h1>

        <div class="pr-patient">
            <div>
                <p>${ ui.message("rwandaemr.pathology.print.patientName") } ${ text(patientName) }</p>
                <p>${ ui.message("rwandaemr.pathology.print.primaryCareId") } ${ text(patientIdentifier) }</p>
                <p>${ ui.message("rwandaemr.pathology.print.birthdate") } ${ text(birthdate) }</p>
                <p>${ ui.message("rwandaemr.pathology.print.gender") } ${ text(gender) }</p>
            </div>
            <div>
                <p>${ ui.message("rwandaemr.cytology.print.orderingClinician") } ${ text(orderingClinician) }</p>
                <p>${ ui.message("rwandaemr.cytology.print.specimenSource") } ${ text(specimenSource) }</p>
                <p>${ ui.message("rwandaemr.cytology.print.collectionDate") } ${ text(collectionDate) }</p>
                <p>${ ui.message("rwandaemr.pathology.print.signoutDate") } ${ text(signoutDate) }</p>
            </div>
        </div>

        <% if (clinicalHistory || specimenAdequacy || macroscopicDescription || microscopicFindings || conclusion) { %>
        <h2>${ ui.message("rwandaemr.cytology.print.cytopathology") }</h2>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.clinicalHistory") }</span><div class="pr-text">${ text(clinicalHistory) }</div></div>
        <div class="pr-section"><span class="pr-label" style="display: inline">${ ui.message("rwandaemr.cytology.print.specimenAdequacy") }</span> ${ text(specimenAdequacy) }</div>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.macroscopicDescription") }</span><div class="pr-text">${ text(macroscopicDescription) }</div></div>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.microscopicFindings") }</span><div class="pr-text">${ text(microscopicFindings) }</div></div>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.conclusion") }</span><div class="pr-text">${ text(conclusion) }</div></div>
        <% } %>

        <% /* The results the routine lab reported for the tests ordered with the request, as HTML (CytologyLabResultsHtml) */ %>
        <% if (labTests || labTestsComments) { %>
        <h2>${ ui.message("rwandaemr.cytology.print.microbiologyBiochemistry") }</h2>
        ${ labTests ?: "" }
        <% if (labTestsComments) { %>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.comments") }</span><div class="pr-text">${ text(labTestsComments) }</div></div>
        <% } %>
        <% } %>

        <% if (cellCount || cellCountComments) { %>
        <h2>${ ui.message("rwandaemr.cytology.print.cellCount") }</h2>
        ${ cellCount ?: "" }
        <% if (cellCountComments) { %>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.comments") }</span><div class="pr-text">${ text(cellCountComments) }</div></div>
        <% } %>
        <% } %>

        <% if (redBloodCells || whiteBloodCells || platelets || pbfConclusion) { %>
        <h2>${ ui.message("rwandaemr.cytology.print.pbf") }</h2>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.redBloodCells") }</span><div class="pr-text">${ text(redBloodCells) }</div></div>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.whiteBloodCells") }</span><div class="pr-text">${ text(whiteBloodCells) }</div></div>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.platelets") }</span><div class="pr-text">${ text(platelets) }</div></div>
        <div class="pr-section"><span class="pr-label">${ ui.message("rwandaemr.cytology.print.pbfConclusion") }</span><div class="pr-text">${ text(pbfConclusion) }</div></div>
        <% } %>

        <div class="pr-validated">
            <span class="pr-label">${ ui.message("rwandaemr.cytology.print.reportingPathologist") }</span> ${ text(pathologist) }
            &nbsp;${ ui.message("rwandaemr.pathology.print.validatedOn") } ${ text(signoutDate) }
        </div>

        <div class="pr-footer">${ ui.message("rwandaemr.pathology.print.printed") } ${ printedOn }</div>
    </div>
    <script type="text/javascript">
        window.addEventListener('load', function() { window.print(); });
    </script>
<% } %>
</body>
</html>
