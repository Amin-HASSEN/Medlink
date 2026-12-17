"""Local, deterministic SOAP 1.1 test service. Accept synthetic identifiers only."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from uuid import UUID
from xml.etree import ElementTree

SERVICE = "urn:medilink:hospital:v1"
WSDL = f"""<?xml version="1.0" encoding="UTF-8"?>
<definitions xmlns="http://schemas.xmlsoap.org/wsdl/" xmlns:xsd="http://www.w3.org/2001/XMLSchema"
 xmlns:soap="http://schemas.xmlsoap.org/wsdl/soap/" xmlns:h="{SERVICE}" targetNamespace="{SERVICE}">
 <types><xsd:schema targetNamespace="{SERVICE}" elementFormDefault="qualified">
  <xsd:element name="GetPatientReference"><xsd:complexType><xsd:sequence>
   <xsd:element name="patientId" type="xsd:string"/>
  </xsd:sequence></xsd:complexType></xsd:element>
  <xsd:element name="GetPatientReferenceResponse"><xsd:complexType><xsd:sequence>
   <xsd:element name="reference" type="xsd:string"/>
  </xsd:sequence></xsd:complexType></xsd:element>
 </xsd:schema></types>
 <message name="Request"><part name="parameters" element="h:GetPatientReference"/></message>
 <message name="Response"><part name="parameters" element="h:GetPatientReferenceResponse"/></message>
 <portType name="HospitalPort"><operation name="GetPatientReference"><input message="h:Request"/>
  <output message="h:Response"/></operation></portType>
 <binding name="HospitalSoap" type="h:HospitalPort"><soap:binding style="document" transport="http://schemas.xmlsoap.org/soap/http"/>
  <operation name="GetPatientReference"><soap:operation soapAction="GetPatientReference"/>
   <input><soap:body use="literal"/></input><output><soap:body use="literal"/></output>
  </operation>
 </binding>
 <service name="Hospital"><port name="HospitalPort" binding="h:HospitalSoap"><soap:address location="/soap"/></port></service>
</definitions>"""

class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def xml(self, text):
        body = text.encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/xml; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        if self.path == "/wsdl":
            self.xml(WSDL)
        else:
            self.send_error(404)

    def do_POST(self):
        if self.path != "/soap":
            self.send_error(404)
            return
        try:
            size = int(self.headers["Content-Length"])
            if not 0 < size < 8192:
                raise ValueError()
            xml = self.rfile.read(size)
            if b"<!DOCTYPE" in xml.upper():
                raise ValueError()
            value = ElementTree.fromstring(xml).find(f".//{{{SERVICE}}}patientId")
            identifier = UUID(value.text)
        except (TypeError, ValueError, AttributeError, ElementTree.ParseError):
            self.send_error(400)
            return
        self.xml(f"""<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" xmlns:h="{SERVICE}">
        <s:Body><h:GetPatientReferenceResponse><h:reference>LOCAL-{identifier.hex.upper()}</h:reference>
        </h:GetPatientReferenceResponse></s:Body></s:Envelope>""")

if __name__ == "__main__":
    ThreadingHTTPServer(("", 8090), Handler).serve_forever()
